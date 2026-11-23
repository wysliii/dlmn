"""
中国区气象批量下载与 UTC+8 标准化单元测试（纯标准库 + 离线 Mock，无需外网）。
"""

from __future__ import annotations

import asyncio
import csv
import io
import json
import sys
import tempfile
import time
import unittest
from datetime import datetime, timedelta
from pathlib import Path
from typing import Any

SCRIPT_DIR = Path(__file__).resolve().parent
if str(SCRIPT_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPT_DIR))

from download_china_weather import (  # noqa: E402
    AsyncTokenBucketRateLimiter,
    DownloaderConfig,
    HttpResponse,
    RegionSeed,
    generate_upsert_sql,
    load_region_seeds,
    run_batch_download,
    select_source_chain,
)
from weather_standardizer import (  # noqa: E402
    HOURS_PER_NON_LEAP_YEAR,
    STANDARD_CSV_HEADER,
    WeatherDataQualityError,
    parse_nsrdb_himawari_csv,
    parse_pvgis_tmy_json,
    standardize_to_utc8_8760,
    validate_existing_standard_csv,
)


def _solar_ghi_for_utc_hour(hour_utc: int, *, peak_ghi: float = 800.0) -> float:
    """构造中国区典型太阳曲线：04:00 UTC（即 12:00 CST 正午）达到峰值。"""
    # 白天对应 UTC 23..23? 不，CST 06:00..18:00 对应 UTC 22:00..次日10:00
    cst_hour = (hour_utc + 8) % 24
    if 6 <= cst_hour <= 18:
        # 在 cst_hour == 12 (hour_utc == 4) 时达到峰值
        import math

        angle = (cst_hour - 6) / 12.0 * math.pi
        return round(peak_ghi * math.sin(angle), 3)
    return 0.0


def build_mock_pvgis_json(
    *,
    lat: float = 31.2304,
    lon: float = 121.4737,
    elevation: float = 12.5,
    include_leap_day: bool = False,
    missing_utc_indices: set[int] | None = None,
    invert_day_night: bool = False,
) -> dict[str, Any]:
    """构造混合历史年份（如 1 月取 2016、12 月取 2019）的 PVGIS 5.3 TMY JSON。"""
    missing_utc_indices = missing_utc_indices or set()
    # 非闰年或闰年基准生成月日表，但各月替换不同历史年份以模拟真实 TMY
    base_year = 2016 if include_leap_day else 2019
    total_hours = 8784 if include_leap_day else 8760
    year_by_month = {
        1: 2016,
        2: 2016 if include_leap_day else 2017,
        3: 2015,
        4: 2018,
        5: 2014,
        6: 2019,
        7: 2013,
        8: 2017,
        9: 2016,
        10: 2015,
        11: 2018,
        12: 2019,
    }
    start = datetime(base_year, 1, 1, 0, 0)
    records = []
    for idx in range(total_hours):
        if idx in missing_utc_indices:
            continue
        dt = start + timedelta(hours=idx)
        tmy_year = year_by_month[dt.month]
        utc_h = (dt.hour + 12) % 24 if invert_day_night else dt.hour
        ghi = _solar_ghi_for_utc_hour(utc_h)
        # 在 12-31 20:00 UTC 打个明显标记，测试跨年环形卷绕落到 01-01 04:00+08:00
        if dt.month == 12 and dt.day == 31 and dt.hour == 20:
            temp = -9.9
        elif dt.month == 1 and dt.day == 1 and dt.hour == 4:
            temp = 18.8  # 01-01 04:00 UTC -> 01-01 12:00+08:00 正午
        else:
            temp = 15.0

        records.append({
            "time(UTC)": f"{tmy_year}{dt.month:02d}{dt.day:02d}:{dt.hour:02d}00",
            "G(h)": ghi,
            "Gb(n)": round(ghi * 0.75, 3),
            "Gd(h)": round(ghi * 0.25, 3),
            "T2m": temp,
            "WS10m": 2.5,
        })

    return {
        "inputs": {
            "location": {
                "latitude": lat,
                "longitude": lon,
                "elevation": elevation,
            },
            "meteo_data": {"radiation_db": "PVGIS-ERA5", "meteo_db": "ERA5"},
        },
        "outputs": {"tmy_hourly": records},
    }


def build_mock_nsrdb_csv(
    *,
    lat: float = 31.23,
    lon: float = 121.47,
    elevation: float = 8.0,
    minute: int = 0,
    tz_offset: int = 0,
) -> str:
    """构造 NSRDB Himawari TMY 标准 2 行元数据 + 数据表头 + 8760 行 CSV。"""
    buf = io.StringIO()
    writer = csv.writer(buf, lineterminator="\n")
    writer.writerow(["Source", "Location ID", "City", "State", "Country", "Latitude", "Longitude", "Time Zone", "Elevation"])
    writer.writerow(["NSRDB", "1001", "Shanghai", "-", "China", f"{lat}", f"{lon}", f"{tz_offset}", f"{elevation}"])
    writer.writerow(["Year", "Month", "Day", "Hour", "Minute", "GHI", "DNI", "DHI", "Temperature", "Wind Speed"])

    start = datetime(2020, 1, 1, 0, 0)
    # 用 2019 非闰年步进，写入 year=2020 模拟 NSRDB tmy-2020
    non_leap_start = datetime(2019, 1, 1, 0, 0)
    for idx in range(8760):
        dt = non_leap_start + timedelta(hours=idx)
        utc_hour = (dt.hour - tz_offset) % 24
        ghi = _solar_ghi_for_utc_hour(utc_hour)
        writer.writerow([
            2020,
            dt.month,
            dt.day,
            dt.hour,
            minute,
            f"{ghi:.3f}",
            f"{ghi * 0.8:.3f}",
            f"{ghi * 0.2:.3f}",
            "20.0",
            "3.1",
        ])
    return buf.getvalue()


class FakeHttpFetcher:
    """基于队列脚本的异步 HTTP Mock，不发起任何真实网络请求。"""

    def __init__(self) -> None:
        self.calls: list[tuple[str, dict[str, Any]]] = []
        self._pvgis_queue: list[HttpResponse] = []
        self._nsrdb_queue: list[HttpResponse] = []
        self.default_pvgis_handler = None
        self.default_nsrdb_handler = None

    def push_pvgis_responses(self, *responses: HttpResponse) -> None:
        self._pvgis_queue.extend(responses)

    def push_nsrdb_responses(self, *responses: HttpResponse) -> None:
        self._nsrdb_queue.extend(responses)

    async def get(self, url: str, params: dict[str, Any], timeout_sec: float) -> HttpResponse:
        self.calls.append((url, dict(params)))
        if "re.jrc.ec.europa.eu" in url:
            if self._pvgis_queue:
                return self._pvgis_queue.pop(0)
            if self.default_pvgis_handler is not None:
                return self.default_pvgis_handler(params)
            lat = float(params["lat"])
            lon = float(params["lon"])
            return HttpResponse(200, json.dumps(build_mock_pvgis_json(lat=lat, lon=lon)), {})

        if "developer.nrel.gov" in url:
            if self._nsrdb_queue:
                return self._nsrdb_queue.pop(0)
            if self.default_nsrdb_handler is not None:
                return self.default_nsrdb_handler(params)
            return HttpResponse(200, build_mock_nsrdb_csv(), {})

        return HttpResponse(404, "unknown url", {})


class WeatherStandardizerTests(unittest.TestCase):
    def test_pvgis_utc_to_utc8_ring_alignment_and_leap_removal(self) -> None:
        payload = build_mock_pvgis_json(include_leap_day=True)
        points, meta = parse_pvgis_tmy_json(payload)
        self.assertEqual(len(points), 8784)
        self.assertEqual(meta["altitude_m"], 12.5)

        res = standardize_to_utc8_8760(
            points,
            ref_year=2026,
            lon_wgs84=121.4737,
            altitude_m=meta["altitude_m"],
        )
        self.assertEqual(len(res.rows), HOURS_PER_NON_LEAP_YEAR)
        self.assertEqual(res.dropped_leap_hours, 24)
        self.assertEqual(res.interpolated_hours, 0)
        self.assertFalse(res.half_hour_aligned)

        # 首尾时间戳严格覆盖 2026-01-01T00:00:00+08:00 .. 2026-12-31T23:00:00+08:00
        self.assertEqual(res.rows[0].timestamp, "2026-01-01T00:00:00+08:00")
        self.assertEqual(res.rows[-1].timestamp, "2026-12-31T23:00:00+08:00")
        self.assertFalse(any("-02-29T" in r.timestamp for r in res.rows))

        # 验证跨年环形卷绕：12-31 20:00 UTC -> 01-01 04:00+08:00 (index=4)
        self.assertEqual(res.rows[4].timestamp, "2026-01-01T04:00:00+08:00")
        self.assertAlmostEqual(res.rows[4].temp_air, -9.9, places=3)

        # 验证正午对齐：01-01 04:00 UTC -> 01-01 12:00+08:00 (index=12)
        self.assertEqual(res.rows[12].timestamp, "2026-01-01T12:00:00+08:00")
        self.assertAlmostEqual(res.rows[12].temp_air, 18.8, places=3)
        self.assertAlmostEqual(res.rows[12].ghi, 800.0, places=3)
        self.assertEqual(res.rows[0].ghi, 0.0)

    def test_nsrdb_half_hour_alignment_conserves_annual_ghi(self) -> None:
        csv_text = build_mock_nsrdb_csv(minute=30, tz_offset=0, elevation=15.0)
        points, meta = parse_nsrdb_himawari_csv(csv_text)
        raw_total_ghi = sum(p.ghi for p in points)

        res = standardize_to_utc8_8760(
            points,
            ref_year=2026,
            lon_wgs84=121.47,
            altitude_m=meta["altitude_m"],
        )
        self.assertTrue(res.half_hour_aligned)
        self.assertEqual(len(res.rows), 8760)
        aligned_total_ghi = sum(r.ghi for r in res.rows)
        self.assertLess(abs(aligned_total_ghi - raw_total_ghi), 2.0)  # 四舍五入3位小数微差以内

    def test_missing_hours_interpolation_and_overflow_rejection(self) -> None:
        # 缺失 6 小时（允许上限 24） -> 成功插值补齐
        payload_ok = build_mock_pvgis_json(missing_utc_indices={10, 11, 12, 100, 101, 102})
        pts_ok, _ = parse_pvgis_tmy_json(payload_ok)
        res_ok = standardize_to_utc8_8760(pts_ok, ref_year=2026, lon_wgs84=121.47, max_missing_hours=24)
        self.assertEqual(res_ok.interpolated_hours, 6)
        self.assertEqual(len(res_ok.rows), 8760)

        # 缺失 48 小时 -> 抛出质量异常
        payload_bad = build_mock_pvgis_json(missing_utc_indices=set(range(100, 148)))
        pts_bad, _ = parse_pvgis_tmy_json(payload_bad)
        with self.assertRaises(WeatherDataQualityError):
            standardize_to_utc8_8760(pts_bad, ref_year=2026, lon_wgs84=121.47, max_missing_hours=24)

    def test_solar_alignment_guard_rejects_inverted_timezone(self) -> None:
        payload_inverted = build_mock_pvgis_json(invert_day_night=True)
        pts, _ = parse_pvgis_tmy_json(payload_inverted)
        with self.assertRaises(WeatherDataQualityError):
            standardize_to_utc8_8760(pts, ref_year=2026, lon_wgs84=121.47, verify_solar_alignment=True)


class DownloaderWorkflowTests(unittest.IsolatedAsyncioTestCase):
    def test_seed_csv_validity_and_east_west_coverage(self) -> None:
        seed_path = SCRIPT_DIR / "data" / "china_regions_sample.csv"
        seeds = load_region_seeds(seed_path)
        self.assertGreaterEqual(len(seeds), 40)
        west_seeds = [s for s in seeds if s.lon < 80.0]
        east_seeds = [s for s in seeds if s.lon >= 80.0]
        self.assertGreaterEqual(len(west_seeds), 5)
        self.assertGreaterEqual(len(east_seeds), 30)

        self.assertEqual(select_source_chain(75.99, "auto", True), ["PVGIS"])
        self.assertEqual(select_source_chain(121.47, "auto", True), ["NSRDB", "PVGIS"])
        self.assertEqual(select_source_chain(121.47, "auto", False), ["PVGIS"])

    async def test_east_fallback_and_west_direct_routing(self) -> None:
        shanghai = RegionSeed("310100", "上海市", "上海市", 31.2304, 121.4737)
        kashi = RegionSeed("653101", "新疆维吾尔自治区", "喀什市", 39.4677, 75.9897)

        fetcher = FakeHttpFetcher()
        # 上海先命中 NSRDB，但模拟 NSRDB 返回 400（非重试错误），触发自动降级至 PVGIS
        fetcher.push_nsrdb_responses(HttpResponse(400, "outside coverage", {}))

        with tempfile.TemporaryDirectory() as tmpdir:
            out_dir = Path(tmpdir) / "weather"
            cfg = DownloaderConfig(
                regions_csv=SCRIPT_DIR / "data" / "china_regions_sample.csv",
                output_dir=out_dir,
                nrel_api_key="test-key",
                base_backoff_sec=0.01,
                max_backoff_sec=0.02,
            )
            records = await run_batch_download([shanghai, kashi], cfg, fetcher=fetcher)
            self.assertEqual(len(records), 2)

            sh_rec, ks_rec = records
            self.assertEqual(sh_rec.status, "READY")
            self.assertEqual(sh_rec.data_source, "PVGIS")
            self.assertTrue(sh_rec.fallback_used)
            self.assertEqual(sh_rec.file_path, "/data/weather/310100_31.2304_121.4737.csv")

            self.assertEqual(ks_rec.status, "READY")
            self.assertEqual(ks_rec.data_source, "PVGIS")
            self.assertFalse(ks_rec.fallback_used)

            # 喀什 (lon < 80°E) 绝对不能请求 NSRDB，整轮仅有 1 次 NSRDB 调用（上海）和 2 次 PVGIS 调用
            nsrdb_calls = [c for c in fetcher.calls if "developer.nrel.gov" in c[0]]
            pvgis_calls = [c for c in fetcher.calls if "re.jrc.ec.europa.eu" in c[0]]
            self.assertEqual(len(nsrdb_calls), 1)
            self.assertEqual(len(pvgis_calls), 2)

            # 验证落盘文件格式与 --skip-existing 复用
            local_csv = Path(sh_rec.local_file_path)
            is_valid, sha = validate_existing_standard_csv(local_csv)
            self.assertTrue(is_valid)
            self.assertEqual(sha, sh_rec.checksum_sha256)

            with open(local_csv, "r", encoding="utf-8", newline="") as fh:
                rows = list(csv.reader(fh))
            self.assertEqual(tuple(rows[0]), STANDARD_CSV_HEADER)
            self.assertEqual(len(rows), 8761)  # 1 header + 8760 data rows

            # 再次运行应命中本地校验跳过 HTTP 请求
            prev_call_count = len(fetcher.calls)
            records_cached = await run_batch_download([shanghai, kashi], cfg, fetcher=fetcher)
            self.assertEqual(len(fetcher.calls), prev_call_count)
            self.assertTrue(all(r.attempts == 0 and r.status == "READY" for r in records_cached))

            # 验证 SQL 导出内容
            sql_text = generate_upsert_sql(records)
            self.assertIn("INSERT INTO `weather_grid_index`", sql_text)
            self.assertIn("ON DUPLICATE KEY UPDATE", sql_text)
            self.assertIn("/data/weather/310100_31.2304_121.4737.csv", sql_text)
            self.assertIn("653101", sql_text)

    async def test_retry_on_429_and_529_with_backoff(self) -> None:
        kashi = RegionSeed("653101", "新疆维吾尔自治区", "喀什市", 39.4677, 75.9897)
        fetcher = FakeHttpFetcher()
        fetcher.push_pvgis_responses(
            HttpResponse(429, "Too Many Requests", {"retry-after": "0.01"}),
            HttpResponse(529, "Site is overloaded", {}),
            HttpResponse(200, json.dumps(build_mock_pvgis_json(lat=kashi.lat, lon=kashi.lon)), {}),
        )
        sleep_durations: list[float] = []

        async def fake_sleep(sec: float) -> None:
            sleep_durations.append(sec)

        with tempfile.TemporaryDirectory() as tmpdir:
            cfg = DownloaderConfig(
                regions_csv=SCRIPT_DIR / "data" / "china_regions_sample.csv",
                output_dir=Path(tmpdir),
                max_retries=4,
                base_backoff_sec=0.01,
                max_backoff_sec=0.05,
            )
            records = await run_batch_download([kashi], cfg, fetcher=fetcher, sleep_fn=fake_sleep)
            self.assertEqual(records[0].status, "READY")
            self.assertEqual(records[0].attempts, 3)
            self.assertEqual(len(sleep_durations), 2)
            self.assertGreaterEqual(sleep_durations[0], 0.01)

    async def test_pvgis_rate_limit_clamping_and_throttling(self) -> None:
        cfg = DownloaderConfig(
            regions_csv=SCRIPT_DIR / "data" / "china_regions_sample.csv",
            output_dir=Path("."),
            pvgis_rps=25.0,
            pvgis_concurrency=50,
        ).normalized()
        self.assertEqual(cfg.pvgis_rps, 10.0)
        self.assertEqual(cfg.pvgis_concurrency, 10)

        limiter = AsyncTokenBucketRateLimiter(rate_per_sec=10.0, max_burst=1.0)
        t0 = time.monotonic()
        for _ in range(4):
            await limiter.acquire()
        elapsed = time.monotonic() - t0
        # 第 1 个令牌立即获取，后续 3 个按 10 req/s 至少耗费约 ~0.27s+
        self.assertGreaterEqual(elapsed, 0.25)


if __name__ == "__main__":
    unittest.main(verbosity=2)
