"""
中国区典型气象年（TMY）批量下载与 UTC+8 标准化落盘脚本。

功能特性：
1. 数据源路由策略：
   - 中国中东部（经度 >= 80°E）：若配置 NREL_API_KEY 则优先使用 NSRDB Himawari TMY（4km），
     失败或超范围自动降级 PVGIS 5.3 TMY (ERA5)；未配置 NREL_API_KEY 时自动走 PVGIS 兜底。
   - 中国西部（经度 < 80°E）：直接使用 PVGIS 5.3 TMY API（ERA5）。
2. 限流与重试：
   - PVGIS 请求速率强制上限 <= 10 次/秒、并发强制 <= 10；
   - 遇到 HTTP 429 / 529 / 5xx 或网络超时，按 Retry-After 与指数退避+抖动自动重试。
3. 标准化落盘：
   - 统一转换为 UTC+8（北京时间）、剔除闰年 2 月 29 日、严格 8760 行 6 列 UTF-8 CSV。
4. 索引入库：
   - 支持直接通过 MySQL 参数 / 环境变量批量 UPSERT 至 `weather_grid_index` 表；
   - 也支持导出幂等 SQL 文件 (`--output-sql`) 及清单 `weather_manifest.json`。

运行示例：
  python download_china_weather.py --limit 5 --output-sql ./weather_seed.sql
"""

from __future__ import annotations

import argparse
import asyncio
import csv
import json
import logging
import os
import random
import sys
import time
from dataclasses import asdict, dataclass
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Awaitable, Callable, Mapping, Protocol, Sequence

SCRIPT_DIR = Path(__file__).resolve().parent
if str(SCRIPT_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPT_DIR))

from weather_standardizer import (  # noqa: E402
    HOURS_PER_NON_LEAP_YEAR,
    WeatherDataQualityError,
    parse_nsrdb_himawari_csv,
    parse_pvgis_tmy_json,
    standardize_to_utc_8760,
    validate_existing_standard_csv,
    write_standard_csv_atomic,
)

LOGGER = logging.getLogger("china_weather_downloader")

NSRDB_HIMAWARI_TMY_URL = "https://developer.nlr.gov/api/nsrdb/v2/solar/himawari-tmy-download.csv"
PVGIS_TMY_V53_URL = "https://re.jrc.ec.europa.eu/api/v5_3/tmy"
EAST_WEST_LON_THRESHOLD = 80.0
PVGIS_HARD_MAX_RPS = 10.0
PVGIS_HARD_MAX_CONCURRENCY = 10
RETRYABLE_STATUS_CODES = {429, 500, 502, 503, 504, 529}


@dataclass(frozen=True)
class RegionSeed:
    """待抓取的中国区 WGS-84 点位定义。"""

    region_code: str
    province: str
    city: str
    lat: float
    lon: float


@dataclass(frozen=True)
class HttpResponse:
    """与具体 HTTP 客户端解耦的轻量响应对象。"""

    status_code: int
    text: str
    headers: Mapping[str, str]


class AsyncHttpFetcher(Protocol):
    """异步 HTTP GET 接口（便于生产使用 httpx、测试注入 Mock）。"""

    async def get(self, url: str, params: dict[str, Any], timeout_sec: float) -> HttpResponse:
        ...


class HttpxAsyncFetcher:
    """基于 httpx.AsyncClient 的生产 HTTP 请求实现。"""

    def __init__(self, client: Any) -> None:
        self._client = client

    async def get(self, url: str, params: dict[str, Any], timeout_sec: float) -> HttpResponse:
        resp = await self._client.get(url, params=params, timeout=timeout_sec)
        return HttpResponse(
            status_code=int(resp.status_code),
            text=resp.text,
            headers={k.lower(): v for k, v in resp.headers.items()},
        )


class AsyncTokenBucketRateLimiter:
    """
    基于 monotonic 时钟的异步令牌桶限流器。
    保证长期平均发送速率 <= rate_per_sec，初始允许小突发 max_burst。
    """

    def __init__(self, rate_per_sec: float, max_burst: float = 1.0) -> None:
        if rate_per_sec <= 0:
            raise ValueError(f"rate_per_sec 必须 > 0，实际: {rate_per_sec}")
        if max_burst < 1.0:
            raise ValueError(f"max_burst 必须 >= 1.0，实际: {max_burst}")
        self.rate_per_sec = float(rate_per_sec)
        self.capacity = float(max_burst)
        self._tokens = float(max_burst)
        self._last_refill = time.monotonic()
        self._lock = asyncio.Lock()

    async def acquire(self) -> None:
        while True:
            async with self._lock:
                now = time.monotonic()
                elapsed = max(0.0, now - self._last_refill)
                self._tokens = min(self.capacity, self._tokens + elapsed * self.rate_per_sec)
                self._last_refill = now

                if self._tokens >= 1.0:
                    self._tokens -= 1.0
                    return
                wait_seconds = (1.0 - self._tokens) / self.rate_per_sec

            await asyncio.sleep(wait_seconds)


@dataclass(frozen=True)
class DownloaderConfig:
    """下载任务全局运行参数。"""

    regions_csv: Path
    output_dir: Path
    db_path_prefix: str = "/data/weather"
    ref_year: int = 2026
    force_source: str = "auto"  # auto / nsrdb / pvgis
    nrel_api_key: str = ""
    nrel_email: str = "pv-sim@example.com"
    nsrdb_names: str = "tmy-2020"
    pvgis_rps: float = 5.0
    pvgis_concurrency: int = 5
    nsrdb_rps: float = 1.0
    nsrdb_concurrency: int = 2
    max_retries: int = 6
    base_backoff_sec: float = 1.5
    max_backoff_sec: float = 60.0
    timeout_sec: float = 45.0
    skip_existing: bool = True
    upgrade_to_nsrdb: bool = False
    max_missing_hours: int = 24
    region_codes: tuple[str, ...] = ()
    limit: int | None = None

    def normalized(self) -> "DownloaderConfig":
        """校验并强制执行 PVGIS <= 10 次/秒 的硬性流控边界。"""
        clamped_pvgis_rps = min(max(0.1, float(self.pvgis_rps)), PVGIS_HARD_MAX_RPS)
        clamped_pvgis_conc = min(max(1, int(self.pvgis_concurrency)), PVGIS_HARD_MAX_CONCURRENCY)
        if self.pvgis_rps > PVGIS_HARD_MAX_RPS:
            LOGGER.warning(
                "PVGIS 请求速率 %.2f 次/秒超出安全上限，已自动钳位至 %.1f 次/秒",
                self.pvgis_rps,
                PVGIS_HARD_MAX_RPS,
            )
        if self.pvgis_concurrency > PVGIS_HARD_MAX_CONCURRENCY:
            LOGGER.warning(
                "PVGIS 并发数 %d 超出安全上限，已自动钳位至 %d",
                self.pvgis_concurrency,
                PVGIS_HARD_MAX_CONCURRENCY,
            )
        return DownloaderConfig(
            regions_csv=self.regions_csv,
            output_dir=self.output_dir,
            db_path_prefix=self.db_path_prefix.rstrip("/") or "/data/weather",
            ref_year=self.ref_year,
            force_source=self.force_source.lower().strip(),
            nrel_api_key=self.nrel_api_key.strip(),
            nrel_email=self.nrel_email.strip() or "pv-sim@example.com",
            nsrdb_names=self.nsrdb_names.strip() or "tmy-2020",
            pvgis_rps=clamped_pvgis_rps,
            pvgis_concurrency=clamped_pvgis_conc,
            nsrdb_rps=max(0.1, float(self.nsrdb_rps)),
            nsrdb_concurrency=max(1, int(self.nsrdb_concurrency)),
            max_retries=max(0, int(self.max_retries)),
            base_backoff_sec=max(0.01, float(self.base_backoff_sec)),
            max_backoff_sec=max(0.05, float(self.max_backoff_sec)),
            timeout_sec=max(1.0, float(self.timeout_sec)),
            skip_existing=bool(self.skip_existing),
            upgrade_to_nsrdb=bool(self.upgrade_to_nsrdb),
            max_missing_hours=max(0, int(self.max_missing_hours)),
            region_codes=tuple(c.strip() for c in self.region_codes if c.strip()),
            limit=self.limit,
        )


@dataclass(frozen=True)
class WeatherGridRecord:
    """与数据库 weather_grid_index 一一对应的处理结果记录。"""

    region_code: str
    province: str
    city: str
    lat: float
    lon: float
    altitude: float
    data_source: str
    file_path: str
    local_file_path: str
    row_count: int
    checksum_sha256: str | None
    status: str
    fallback_used: bool = False
    error_message: str | None = None
    attempts: int = 0
    irradiance_time_offset_minutes: int = 30


def load_region_seeds(
    csv_path: Path,
    *,
    region_codes: Sequence[str] = (),
    limit: int | None = None,
) -> list[RegionSeed]:
    """读取中国区 WGS-84 行政区划点位 CSV 并做基础合法性校验。"""
    if not csv_path.is_file():
        raise FileNotFoundError(f"区域点位 CSV 不存在: {csv_path}")

    filter_set = {c.strip() for c in region_codes if c.strip()}
    seeds: list[RegionSeed] = []
    seen_codes: set[str] = set()

    with open(csv_path, "r", encoding="utf-8-sig", newline="") as fh:
        reader = csv.DictReader(fh)
        required_cols = {"region_code", "province", "city", "lat", "lon"}
        if not reader.fieldnames or not required_cols.issubset({f.strip() for f in reader.fieldnames}):
            raise ValueError(f"区域表 {csv_path} 缺少必须表头 {sorted(required_cols)}，实际: {reader.fieldnames}")

        for row_idx, row in enumerate(reader, start=2):
            code = (row.get("region_code") or "").strip()
            province = (row.get("province") or "").strip()
            city = (row.get("city") or "").strip()
            if not code or not province or not city:
                raise ValueError(f"{csv_path} 第 {row_idx} 行存在空字段: {row}")
            if code in seen_codes:
                raise ValueError(f"{csv_path} 存在重复 region_code: {code}")
            seen_codes.add(code)

            if filter_set and code not in filter_set:
                continue

            lat = float(row["lat"])
            lon = float(row["lon"])
            if not (-90.0 <= lat <= 90.0 and -180.0 <= lon <= 180.0):
                raise ValueError(f"{csv_path} 第 {row_idx} 行经纬度越界: lat={lat}, lon={lon}")

            seeds.append(RegionSeed(region_code=code, province=province, city=city, lat=lat, lon=lon))
            if limit is not None and len(seeds) >= limit:
                break

    if not seeds:
        raise ValueError(f"筛选后无有效待下载区域（文件: {csv_path}, region_codes={list(filter_set)}）")
    return seeds


def select_source_chain(lon: float, force_source: str, has_nrel_key: bool) -> list[str]:
    """
    依据经度与密钥配置返回尝试数据源链：
    - force_source='pvgis' -> ['PVGIS']
    - force_source='nsrdb' -> ['NSRDB']
    - force_source='auto':
        * lon < 80°E -> ['PVGIS']
        * lon >= 80°E 且有 NREL_API_KEY -> ['NSRDB', 'PVGIS']
        * lon >= 80°E 且无 NREL_API_KEY -> ['PVGIS']
    """
    mode = force_source.lower().strip()
    if mode == "pvgis":
        return ["PVGIS"]
    if mode == "nsrdb":
        if not has_nrel_key:
            raise ValueError("已指定 --force-source=nsrdb，但未提供 --nrel-api-key 或环境变量 NREL_API_KEY")
        return ["NSRDB"]
    if mode != "auto":
        raise ValueError(f"不支持的 force_source 参数: {force_source!r}，可选: auto / nsrdb / pvgis")

    if lon < EAST_WEST_LON_THRESHOLD:
        return ["PVGIS"]
    if has_nrel_key:
        return ["NSRDB", "PVGIS"]
    return ["PVGIS"]


def build_nsrdb_request(seed: RegionSeed, cfg: DownloaderConfig) -> tuple[str, dict[str, Any]]:
    """构造 NSRDB Himawari TMY CSV 下载请求。"""
    params = {
        "api_key": cfg.nrel_api_key,
        "wkt": f"POINT({seed.lon:.6f} {seed.lat:.6f})",
        "names": cfg.nsrdb_names,
        "interval": "60",
        "utc": "true",
        "leap_day": "false",
        "attributes": "ghi,dni,dhi,air_temperature,wind_speed",
        "email": cfg.nrel_email,
    }
    return NSRDB_HIMAWARI_TMY_URL, params


def build_pvgis_request(seed: RegionSeed) -> tuple[str, dict[str, Any]]:
    """构造 PVGIS 5.3 TMY JSON 下载请求。"""
    params = {
        "lat": f"{seed.lat:.6f}",
        "lon": f"{seed.lon:.6f}",
        "outputformat": "json",
        "usehorizon": "1",
    }
    return PVGIS_TMY_V53_URL, params


def _parse_retry_after_seconds(headers: Mapping[str, str]) -> float | None:
    raw = headers.get("retry-after") or headers.get("Retry-After")
    if not raw:
        return None
    try:
        sec = float(raw.strip())
        return sec if sec >= 0.0 else None
    except ValueError:
        return None


async def fetch_with_backoff(
    *,
    fetcher: AsyncHttpFetcher,
    url: str,
    params: dict[str, Any],
    rate_limiter: AsyncTokenBucketRateLimiter,
    semaphore: asyncio.Semaphore,
    max_retries: int,
    base_backoff_sec: float,
    max_backoff_sec: float,
    timeout_sec: float,
    source_name: str,
    region_code: str,
    sleep_fn: Callable[[float], Awaitable[None]] = asyncio.sleep,
) -> tuple[HttpResponse, int]:
    """
    带并发信号量、令牌桶限流与 429/529/5xx 指数退避重试的请求器。
    返回: (HttpResponse, 实际尝试次数)
    """
    last_error: Exception | None = None
    attempts = 0

    for attempt in range(max_retries + 1):
        attempts = attempt + 1
        try:
            async with semaphore:
                await rate_limiter.acquire()
                resp = await fetcher.get(url, params, timeout_sec)
        except Exception as exc:
            last_error = exc
            if attempt >= max_retries:
                raise RuntimeError(
                    f"[{region_code}][{source_name}] 请求异常且重试耗尽({attempts}次): {exc}"
                ) from exc
            delay = min(max_backoff_sec, base_backoff_sec * (2 ** attempt)) * random.uniform(0.5, 1.0)
            LOGGER.warning(
                "[%s][%s] 网络异常 (%s)，%.2fs 后执行第 %d/%d 次重试",
                region_code,
                source_name,
                exc,
                delay,
                attempt + 1,
                max_retries,
            )
            await sleep_fn(delay)
            continue

        if resp.status_code == 200:
            return resp, attempts

        if resp.status_code in RETRYABLE_STATUS_CODES:
            if attempt >= max_retries:
                raise RuntimeError(
                    f"[{region_code}][{source_name}] HTTP {resp.status_code} 重试耗尽({attempts}次): {resp.text[:200]}"
                )
            exp_delay = min(max_backoff_sec, base_backoff_sec * (2 ** attempt)) * random.uniform(0.5, 1.0)
            retry_after = _parse_retry_after_seconds(resp.headers)
            delay = max(exp_delay, retry_after) if retry_after is not None else exp_delay
            LOGGER.warning(
                "[%s][%s] 收到 HTTP %d，%.2fs 后执行第 %d/%d 次退避重试",
                region_code,
                source_name,
                resp.status_code,
                delay,
                attempt + 1,
                max_retries,
            )
            await sleep_fn(delay)
            continue

        raise RuntimeError(
            f"[{region_code}][{source_name}] 非重试性 HTTP {resp.status_code}: {resp.text[:300]}"
        )

    raise RuntimeError(f"[{region_code}][{source_name}] 未知失败: {last_error}")


def build_weather_filename(seed: RegionSeed) -> str:
    """生成标准化且跨平台无编码冲突的文件名。"""
    return f"{seed.region_code}_{seed.lat:.4f}_{seed.lon:.4f}.csv"


def _infer_source_from_existing(seed: RegionSeed, has_nrel_key: bool, force_source: str) -> str:
    chain = select_source_chain(seed.lon, force_source, has_nrel_key)
    return chain[0]


def load_existing_manifest(output_dir: Path) -> dict[str, dict[str, Any]]:
    """读取已有的 weather_manifest.json，返回按 region_code 索引的记录映射。"""
    manifest_path = output_dir / "weather_manifest.json"
    if not manifest_path.is_file():
        return {}
    try:
        data = json.loads(manifest_path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as exc:
        LOGGER.warning("读取既有气象清单 %s 失败，将忽略并重扫: %s", manifest_path, exc)
        return {}
    records = data.get("records")
    if not isinstance(records, list):
        return {}
    return {
        str(rec["region_code"]).strip(): rec
        for rec in records
        if isinstance(rec, dict) and rec.get("region_code")
    }


def _record_from_manifest_dict(raw: dict[str, Any]) -> WeatherGridRecord:
    src = str(raw.get("data_source") or "PVGIS")
    return WeatherGridRecord(
        region_code=str(raw["region_code"]),
        province=str(raw.get("province") or ""),
        city=str(raw.get("city") or ""),
        lat=float(raw["lat"]),
        lon=float(raw["lon"]),
        altitude=float(raw.get("altitude") or 0.0),
        data_source=src,
        file_path=str(raw.get("file_path") or ""),
        local_file_path=str(raw.get("local_file_path") or ""),
        row_count=int(raw.get("row_count") or 0),
        checksum_sha256=raw.get("checksum_sha256"),
        status=str(raw.get("status") or "READY"),
        fallback_used=bool(raw.get("fallback_used", False)),
        error_message=raw.get("error_message"),
        attempts=int(raw.get("attempts") or 0),
        irradiance_time_offset_minutes=int(
            raw.get("irradiance_time_offset_minutes", 30 if src == "PVGIS" else 0)
        ),
    )


def _merge_manifest_records(
    existing_manifest: Mapping[str, dict[str, Any]],
    new_records: Sequence[WeatherGridRecord],
) -> list[WeatherGridRecord]:
    """按 region_code 合并增量记录与既有清单，保留未参与本次运行的网格条目顺序。"""
    if not existing_manifest:
        return list(new_records)
    updated_map = {r.region_code: r for r in new_records}
    merged: list[WeatherGridRecord] = []
    seen: set[str] = set()
    for code, raw in existing_manifest.items():
        if code in updated_map:
            merged.append(updated_map[code])
        else:
            merged.append(_record_from_manifest_dict(raw))
        seen.add(code)
    for rec in new_records:
        if rec.region_code not in seen:
            merged.append(rec)
    return merged


async def process_single_region(
    seed: RegionSeed,
    cfg: DownloaderConfig,
    *,
    fetcher: AsyncHttpFetcher,
    pvgis_limiter: AsyncTokenBucketRateLimiter,
    pvgis_sem: asyncio.Semaphore,
    nsrdb_limiter: AsyncTokenBucketRateLimiter,
    nsrdb_sem: asyncio.Semaphore,
    sleep_fn: Callable[[float], Awaitable[None]] = asyncio.sleep,
    existing_record: dict[str, Any] | None = None,
) -> WeatherGridRecord:
    """下载、标准化并原子写入单个行政区划点的 8760 小时气象 CSV。"""
    filename = build_weather_filename(seed)
    local_path = cfg.output_dir / filename
    db_file_path = f"{cfg.db_path_prefix}/{filename}"

    preserved_existing: WeatherGridRecord | None = None
    need_nsrdb_upgrade = False

    if cfg.skip_existing:
        is_valid, existing_sha = validate_existing_standard_csv(local_path)
        if is_valid:
            if existing_record is not None and existing_record.get("checksum_sha256") == existing_sha:
                recorded_source = (
                    str(existing_record.get("data_source") or "").strip().upper()
                    or _infer_source_from_existing(seed, bool(cfg.nrel_api_key), cfg.force_source)
                )
                recorded_altitude = float(existing_record.get("altitude") or 0.0)
                default_off = 30 if recorded_source == "PVGIS" else 0
                recorded_offset = int(existing_record.get("irradiance_time_offset_minutes", default_off))
            else:
                recorded_source = _infer_source_from_existing(seed, bool(cfg.nrel_api_key), cfg.force_source)
                recorded_altitude = 0.0
                recorded_offset = 30 if recorded_source == "PVGIS" else 0

            need_nsrdb_upgrade = (
                cfg.upgrade_to_nsrdb
                and bool(cfg.nrel_api_key)
                and seed.lon >= EAST_WEST_LON_THRESHOLD
                and recorded_source != "NSRDB"
            )
            preserved_existing = WeatherGridRecord(
                region_code=seed.region_code,
                province=seed.province,
                city=seed.city,
                lat=seed.lat,
                lon=seed.lon,
                altitude=recorded_altitude,
                data_source=recorded_source,
                file_path=db_file_path,
                local_file_path=str(local_path),
                row_count=HOURS_PER_NON_LEAP_YEAR,
                checksum_sha256=existing_sha,
                status="READY",
                fallback_used=False,
                attempts=0,
                irradiance_time_offset_minutes=recorded_offset,
            )
            if not need_nsrdb_upgrade:
                LOGGER.info(
                    "[%s %s] 本地已存在合法 8760 标准文件 (%s)，跳过下载",
                    seed.region_code,
                    seed.city,
                    recorded_source,
                )
                return preserved_existing

    source_chain = ["NSRDB"] if need_nsrdb_upgrade else select_source_chain(
        seed.lon, cfg.force_source, bool(cfg.nrel_api_key)
    )
    total_attempts = 0
    errors: list[str] = []

    for idx, src in enumerate(source_chain):
        try:
            if src == "NSRDB":
                url, params = build_nsrdb_request(seed, cfg)
                resp, tries = await fetch_with_backoff(
                    fetcher=fetcher,
                    url=url,
                    params=params,
                    rate_limiter=nsrdb_limiter,
                    semaphore=nsrdb_sem,
                    max_retries=cfg.max_retries,
                    base_backoff_sec=cfg.base_backoff_sec,
                    max_backoff_sec=cfg.max_backoff_sec,
                    timeout_sec=cfg.timeout_sec,
                    source_name="NSRDB",
                    region_code=seed.region_code,
                    sleep_fn=sleep_fn,
                )
                total_attempts += tries
                raw_points, meta = parse_nsrdb_himawari_csv(resp.text)
            elif src == "PVGIS":
                url, params = build_pvgis_request(seed)
                resp, tries = await fetch_with_backoff(
                    fetcher=fetcher,
                    url=url,
                    params=params,
                    rate_limiter=pvgis_limiter,
                    semaphore=pvgis_sem,
                    max_retries=cfg.max_retries,
                    base_backoff_sec=cfg.base_backoff_sec,
                    max_backoff_sec=cfg.max_backoff_sec,
                    timeout_sec=cfg.timeout_sec,
                    source_name="PVGIS",
                    region_code=seed.region_code,
                    sleep_fn=sleep_fn,
                )
                total_attempts += tries
                try:
                    payload = json.loads(resp.text)
                except json.JSONDecodeError as exc:
                    raise WeatherDataQualityError(f"PVGIS 响应非合法 JSON: {exc}") from exc
                raw_points, meta = parse_pvgis_tmy_json(payload)
            else:
                raise ValueError(f"未知数据源: {src}")

            default_offset_min = 30 if src == "PVGIS" else 0
            offset_min = int(meta.get("irradiance_time_offset_minutes", default_offset_min))
            standardized = standardize_to_utc_8760(
                raw_points,
                ref_year=cfg.ref_year,
                lon_wgs84=seed.lon,
                altitude_m=float(meta.get("altitude_m", 0.0)),
                source_lat=meta.get("source_lat"),
                source_lon=meta.get("source_lon"),
                max_missing_hours=cfg.max_missing_hours,
                verify_solar_alignment=True,
                irradiance_time_offset_minutes=offset_min,
            )
            checksum = write_standard_csv_atomic(standardized.rows, local_path)

            fallback_used = idx > 0
            LOGGER.info(
                "[%s %s] 成功完成: source=%s, altitude=%.1fm, interp=%d, leap_dropped=%d, time_offset=%dmin",
                seed.region_code,
                seed.city,
                src,
                standardized.altitude_m,
                standardized.interpolated_hours,
                standardized.dropped_leap_hours,
                standardized.irradiance_time_offset_minutes,
            )
            return WeatherGridRecord(
                region_code=seed.region_code,
                province=seed.province,
                city=seed.city,
                lat=seed.lat,
                lon=seed.lon,
                altitude=standardized.altitude_m,
                data_source=src,
                file_path=db_file_path,
                local_file_path=str(local_path),
                row_count=len(standardized.rows),
                checksum_sha256=checksum,
                status="READY",
                fallback_used=fallback_used,
                attempts=total_attempts,
                irradiance_time_offset_minutes=standardized.irradiance_time_offset_minutes,
            )
        except Exception as exc:
            err_msg = f"{src}: {exc}"
            errors.append(err_msg)
            if idx + 1 < len(source_chain):
                LOGGER.warning(
                    "[%s %s] %s 失败 (%s)，自动降级至 %s",
                    seed.region_code,
                    seed.city,
                    src,
                    exc,
                    source_chain[idx + 1],
                )

    combined_err = " | ".join(errors)
    if need_nsrdb_upgrade and preserved_existing is not None:
        LOGGER.warning(
            "[%s %s] NSRDB 升级失败 (%s)，保留本地既有 %s 文件继续可用",
            seed.region_code,
            seed.city,
            combined_err,
            preserved_existing.data_source,
        )
        return WeatherGridRecord(
            region_code=preserved_existing.region_code,
            province=preserved_existing.province,
            city=preserved_existing.city,
            lat=preserved_existing.lat,
            lon=preserved_existing.lon,
            altitude=preserved_existing.altitude,
            data_source=preserved_existing.data_source,
            file_path=preserved_existing.file_path,
            local_file_path=preserved_existing.local_file_path,
            row_count=preserved_existing.row_count,
            checksum_sha256=preserved_existing.checksum_sha256,
            status="READY",
            fallback_used=True,
            error_message=combined_err,
            attempts=total_attempts,
            irradiance_time_offset_minutes=preserved_existing.irradiance_time_offset_minutes,
        )

    LOGGER.error("[%s %s] 所有数据源均失败: %s", seed.region_code, seed.city, combined_err)
    return WeatherGridRecord(
        region_code=seed.region_code,
        province=seed.province,
        city=seed.city,
        lat=seed.lat,
        lon=seed.lon,
        altitude=0.0,
        data_source=source_chain[-1],
        file_path=db_file_path,
        local_file_path=str(local_path),
        row_count=0,
        checksum_sha256=None,
        status="FAILED",
        fallback_used=len(source_chain) > 1,
        error_message=combined_err,
        attempts=total_attempts,
    )


async def run_batch_download(
    seeds: Sequence[RegionSeed],
    cfg: DownloaderConfig,
    *,
    fetcher: AsyncHttpFetcher | None = None,
    sleep_fn: Callable[[float], Awaitable[None]] = asyncio.sleep,
) -> list[WeatherGridRecord]:
    """并发调度批量气象下载与 UTC+8 标准化。"""
    norm_cfg = cfg.normalized()
    norm_cfg.output_dir.mkdir(parents=True, exist_ok=True)

    if norm_cfg.force_source == "auto" and not norm_cfg.nrel_api_key:
        LOGGER.info(
            "未检测到 NREL_API_KEY：经度 >= 80°E 区域将自动使用 PVGIS 5.3 TMY (ERA5) 兜底。"
            "（如需优先使用 NSRDB Himawari 4km，请设置环境变量 NREL_API_KEY）"
        )

    pvgis_limiter = AsyncTokenBucketRateLimiter(
        rate_per_sec=norm_cfg.pvgis_rps,
        max_burst=max(1.0, min(float(norm_cfg.pvgis_concurrency), norm_cfg.pvgis_rps)),
    )
    pvgis_sem = asyncio.Semaphore(norm_cfg.pvgis_concurrency)
    nsrdb_limiter = AsyncTokenBucketRateLimiter(
        rate_per_sec=norm_cfg.nsrdb_rps,
        max_burst=max(1.0, float(norm_cfg.nsrdb_concurrency)),
    )
    nsrdb_sem = asyncio.Semaphore(norm_cfg.nsrdb_concurrency)

    existing_manifest = load_existing_manifest(norm_cfg.output_dir)

    async def execute_with_fetcher(active_fetcher: AsyncHttpFetcher) -> list[WeatherGridRecord]:
        tasks = [
            process_single_region(
                seed,
                norm_cfg,
                fetcher=active_fetcher,
                pvgis_limiter=pvgis_limiter,
                pvgis_sem=pvgis_sem,
                nsrdb_limiter=nsrdb_limiter,
                nsrdb_sem=nsrdb_sem,
                sleep_fn=sleep_fn,
                existing_record=existing_manifest.get(seed.region_code),
            )
            for seed in seeds
        ]
        return list(await asyncio.gather(*tasks))

    if fetcher is not None:
        return await execute_with_fetcher(fetcher)

    try:
        import httpx
    except ImportError as exc:
        raise RuntimeError(
            "缺少依赖 httpx。请在虚拟环境中执行 `pip install -r pv-calc-service/scripts/requirements-weather.txt`"
        ) from exc

    limits = httpx.Limits(
        max_connections=max(20, norm_cfg.pvgis_concurrency + norm_cfg.nsrdb_concurrency + 4),
        max_keepalive_connections=16,
    )
    async with httpx.AsyncClient(limits=limits, follow_redirects=True) as client:
        return await execute_with_fetcher(HttpxAsyncFetcher(client))


def _sql_escape(value: str) -> str:
    return value.replace("\\", "\\\\").replace("'", "''")


def generate_upsert_sql(records: Sequence[WeatherGridRecord]) -> str:
    """生成可直接导入 MySQL 8.0 `weather_grid_index` 的幂等 UPSERT SQL。"""
    ready_records = [r for r in records if r.status == "READY"]
    lines = [
        "-- 由 download_china_weather.py 自动生成的本地气象网格索引入库脚本",
        f"-- 生成时间(UTC+8): {datetime.now(timezone.utc).astimezone().isoformat(timespec='seconds')}",
        f"-- 有效网格数量: {len(ready_records)}",
        "USE `ry_loadsim`;",
        "",
    ]
    for r in ready_records:
        sha_sql = f"'{_sql_escape(r.checksum_sha256)}'" if r.checksum_sha256 else "NULL"
        lines.append(
            "INSERT INTO `weather_grid_index` "
            "(`region_code`, `province`, `city`, `lat`, `lon`, `altitude`, `data_source`, "
            "`file_path`, `row_count`, `checksum_sha256`, `status`) VALUES ("
            f"'{_sql_escape(r.region_code)}', "
            f"'{_sql_escape(r.province)}', "
            f"'{_sql_escape(r.city)}', "
            f"{r.lat:.6f}, "
            f"{r.lon:.6f}, "
            f"{r.altitude:.2f}, "
            f"'{_sql_escape(r.data_source)}', "
            f"'{_sql_escape(r.file_path)}', "
            f"{r.row_count}, "
            f"{sha_sql}, "
            f"'{_sql_escape(r.status)}'"
            ") ON DUPLICATE KEY UPDATE "
            "`province` = VALUES(`province`), "
            "`city` = VALUES(`city`), "
            "`lat` = VALUES(`lat`), "
            "`lon` = VALUES(`lon`), "
            "`altitude` = VALUES(`altitude`), "
            "`data_source` = VALUES(`data_source`), "
            "`file_path` = VALUES(`file_path`), "
            "`row_count` = VALUES(`row_count`), "
            "`checksum_sha256` = VALUES(`checksum_sha256`), "
            "`status` = VALUES(`status`), "
            "`updated_at` = CURRENT_TIMESTAMP;"
        )
    return "\n".join(lines) + "\n"


def upsert_records_to_mysql(
    records: Sequence[WeatherGridRecord],
    *,
    host: str,
    port: int,
    database: str,
    user: str,
    password: str,
) -> int:
    """将处理结果批量写入 MySQL weather_grid_index 表。"""
    ready_records = [r for r in records if r.status == "READY"]
    if not ready_records:
        LOGGER.warning("无 READY 状态记录需要写入 MySQL")
        return 0

    try:
        import pymysql
    except ImportError as exc:
        raise RuntimeError(
            "缺少依赖 pymysql。请在虚拟环境中执行 `pip install -r pv-calc-service/scripts/requirements-weather.txt`"
        ) from exc

    sql = """
        INSERT INTO `weather_grid_index` (
            `region_code`, `province`, `city`, `lat`, `lon`, `altitude`,
            `data_source`, `file_path`, `row_count`, `checksum_sha256`, `status`
        ) VALUES (%s, %s, %s, %s, %s, %s, %s, %s, %s, %s, %s)
        ON DUPLICATE KEY UPDATE
            `province` = VALUES(`province`),
            `city` = VALUES(`city`),
            `lat` = VALUES(`lat`),
            `lon` = VALUES(`lon`),
            `altitude` = VALUES(`altitude`),
            `data_source` = VALUES(`data_source`),
            `file_path` = VALUES(`file_path`),
            `row_count` = VALUES(`row_count`),
            `checksum_sha256` = VALUES(`checksum_sha256`),
            `status` = VALUES(`status`),
            `updated_at` = CURRENT_TIMESTAMP
    """
    params = [
        (
            r.region_code,
            r.province,
            r.city,
            r.lat,
            r.lon,
            r.altitude,
            r.data_source,
            r.file_path,
            r.row_count,
            r.checksum_sha256,
            r.status,
        )
        for r in ready_records
    ]

    conn = pymysql.connect(
        host=host,
        port=port,
        user=user,
        password=password,
        database=database,
        charset="utf8mb4",
        autocommit=False,
    )
    try:
        with conn.cursor() as cursor:
            cursor.executemany(sql, params)
        conn.commit()
    except Exception:
        conn.rollback()
        raise
    finally:
        conn.close()

    return len(params)


def write_manifest(records: Sequence[WeatherGridRecord], output_dir: Path) -> Path:
    manifest_path = output_dir / "weather_manifest.json"
    summary = {
        "total": len(records),
        "ready": sum(1 for r in records if r.status == "READY"),
        "failed": sum(1 for r in records if r.status != "READY"),
        "nsrdb_count": sum(1 for r in records if r.status == "READY" and r.data_source == "NSRDB"),
        "pvgis_count": sum(1 for r in records if r.status == "READY" and r.data_source == "PVGIS"),
        "records": [asdict(r) for r in records],
    }
    manifest_path.write_text(json.dumps(summary, ensure_ascii=False, indent=2), encoding="utf-8")
    return manifest_path


def parse_args(argv: Sequence[str] | None = None) -> argparse.Namespace:
    default_regions = SCRIPT_DIR / "data" / "china_regions_sample.csv"
    default_output = SCRIPT_DIR.parent / "data" / "weather"

    parser = argparse.ArgumentParser(
        description="批量下载中国区 TMY 气象数据并标准化为 UTC+8 8760 小时 CSV"
    )
    parser.add_argument("--regions-csv", type=Path, default=default_regions, help="WGS-84 行政区划点位 CSV 路径")
    parser.add_argument("--region-codes", type=str, default="", help="仅处理指定区划码（逗号分隔，如 310100,653101）")
    parser.add_argument("--limit", type=int, default=None, help="限制仅处理前 N 个点位（适合快速测试）")
    parser.add_argument("--output-dir", type=Path, default=default_output, help="本地标准 CSV 输出目录")
    parser.add_argument("--db-path-prefix", type=str, default="/data/weather", help="写入数据库的容器/共享卷路径前缀")
    parser.add_argument("--ref-year", type=int, default=2026, help="标准化参考非闰年（默认 2026）")
    parser.add_argument("--force-source", choices=["auto", "nsrdb", "pvgis"], default="auto", help="数据源路由模式")
    parser.add_argument("--nrel-api-key", type=str, default=os.getenv("NREL_API_KEY", ""), help="NREL NSRDB API Key")
    parser.add_argument("--nrel-email", type=str, default=os.getenv("NREL_EMAIL", "pv-sim@example.com"), help="NREL 注册邮箱")
    parser.add_argument("--nsrdb-names", type=str, default="tmy-2020", help="NSRDB Himawari TMY 数据集版本")
    parser.add_argument("--pvgis-rps", type=float, default=5.0, help="PVGIS 请求速率上限（<= 10.0 次/秒）")
    parser.add_argument("--pvgis-concurrency", type=int, default=5, help="PVGIS 最大并发连接数（<= 10）")
    parser.add_argument("--nsrdb-rps", type=float, default=1.0, help="NSRDB 请求速率上限（次/秒）")
    parser.add_argument("--nsrdb-concurrency", type=int, default=2, help="NSRDB 最大并发连接数")
    parser.add_argument("--max-retries", type=int, default=6, help="遇 429/529/5xx 最大退避重试次数")
    parser.add_argument("--base-backoff", type=float, default=1.5, help="指数退避基础秒数")
    parser.add_argument("--max-backoff", type=float, default=60.0, help="指数退避最大间隔秒数")
    parser.add_argument("--timeout", type=float, default=45.0, help="单次 HTTP 超时秒数")
    parser.add_argument("--overwrite", action="store_true", help="忽略本地已存在合法 CSV，强制重新下载")
    parser.add_argument(
        "--upgrade-to-nsrdb",
        action="store_true",
        help="对东经 >= 80°E 且当前非 NSRDB 的既有网格增量升级为 NSRDB Himawari 4km（已为 NSRDB 及西部网格跳过）",
    )
    parser.add_argument("--output-sql", type=Path, default=None, help="导出幂等 weather_grid_index 入库 SQL 路径")
    parser.add_argument("--mysql-host", type=str, default=os.getenv("MYSQL_HOST", ""), help="MySQL 主机（传入时自动执行入库）")
    parser.add_argument("--mysql-port", type=int, default=int(os.getenv("MYSQL_PORT", "3306")), help="MySQL 端口")
    parser.add_argument("--mysql-db", type=str, default=os.getenv("MYSQL_DB", "ry_loadsim"), help="MySQL 库名")
    parser.add_argument("--mysql-user", type=str, default=os.getenv("MYSQL_USER", "root"), help="MySQL 用户名")
    parser.add_argument("--mysql-pass", type=str, default=os.getenv("MYSQL_PASS", ""), help="MySQL 密码")
    parser.add_argument("--allow-partial", action="store_true", help="存在失败点位时仍返回退出码 0")
    parser.add_argument("--log-level", default="INFO", choices=["DEBUG", "INFO", "WARNING", "ERROR"])
    return parser.parse_args(argv)


def main(argv: Sequence[str] | None = None) -> int:
    args = parse_args(argv)
    logging.basicConfig(
        level=getattr(logging, args.log_level),
        format="%(asctime)s [%(levelname)s] %(name)s - %(message)s",
    )

    if (
        args.nrel_api_key.strip()
        and args.force_source != "pvgis"
        and args.nrel_email.strip().lower().endswith("@example.com")
    ):
        LOGGER.error(
            "developer.nlr.gov 会拒绝占位邮箱 (%s)，请通过 --nrel-email 或环境变量 NREL_EMAIL 传入真实可用邮箱地址",
            args.nrel_email,
        )
        return 2

    codes = tuple(c.strip() for c in args.region_codes.split(",") if c.strip())
    seeds = load_region_seeds(args.regions_csv, region_codes=codes, limit=args.limit)

    cfg = DownloaderConfig(
        regions_csv=args.regions_csv,
        output_dir=args.output_dir,
        db_path_prefix=args.db_path_prefix,
        ref_year=args.ref_year,
        force_source=args.force_source,
        nrel_api_key=args.nrel_api_key,
        nrel_email=args.nrel_email,
        nsrdb_names=args.nsrdb_names,
        pvgis_rps=args.pvgis_rps,
        pvgis_concurrency=args.pvgis_concurrency,
        nsrdb_rps=args.nsrdb_rps,
        nsrdb_concurrency=args.nsrdb_concurrency,
        max_retries=args.max_retries,
        base_backoff_sec=args.base_backoff,
        max_backoff_sec=args.max_backoff,
        timeout_sec=args.timeout,
        skip_existing=not args.overwrite,
        upgrade_to_nsrdb=args.upgrade_to_nsrdb,
        region_codes=codes,
        limit=args.limit,
    )

    existing_manifest = load_existing_manifest(cfg.output_dir) if (codes or args.limit is not None) else {}
    records = asyncio.run(run_batch_download(seeds, cfg))
    output_records = _merge_manifest_records(existing_manifest, records) if existing_manifest else records
    manifest_path = write_manifest(output_records, cfg.output_dir)

    if args.output_sql is not None:
        args.output_sql.parent.mkdir(parents=True, exist_ok=True)
        args.output_sql.write_text(generate_upsert_sql(output_records), encoding="utf-8")
        LOGGER.info("已导出入库 SQL: %s", args.output_sql)

    if args.mysql_host:
        upserted = upsert_records_to_mysql(
            records,
            host=args.mysql_host,
            port=args.mysql_port,
            database=args.mysql_db,
            user=args.mysql_user,
            password=args.mysql_pass,
        )
        LOGGER.info("已向 MySQL (%s:%d/%s) 写入/更新 %d 条索引", args.mysql_host, args.mysql_port, args.mysql_db, upserted)

    ready_count = sum(1 for r in records if r.status == "READY")
    failed_count = len(records) - ready_count
    LOGGER.info(
        "任务汇总: 总计=%d, 成功=%d, 失败=%d, 清单=%s",
        len(records),
        ready_count,
        failed_count,
        manifest_path,
    )

    if failed_count > 0 and not args.allow_partial:
        return 2
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
