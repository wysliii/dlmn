"""
中国区气象批量下载与原生 UTC 标准化单元测试（纯标准库 + 离线 Mock，无需外网）。
"""

from __future__ import annotations

import asyncio
import csv
import io
import json
import math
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
    write_manifest,
)
from weather_standardizer import (  # noqa: E402
    HOURS_PER_NON_LEAP_YEAR,
    STANDARD_CSV_HEADER,
    WeatherDataQualityError,
    parse_nsrdb_himawari_csv,
    parse_pvgis_tmy_json,
    standardize_to_utc_8760,
    validate_existing_standard_csv,
)


def _solar_ghi_for_utc_hour(
    hour_utc: float,
    *,
    lon_deg: float = 120.0,
    daylight_hours: float = 12.0,
    peak_ghi: float = 800.0,
) -> float:
    """按地方经度构造对称太阳日照曲线（lon=120°E 时正午为 04:00 UTC / 12:00 CST）。"""
    local_solar_hour = (hour_utc + lon_deg / 15.0) % 24.0
    half_span = daylight_hours / 2.0
    diff = local_solar_hour - 12.0
    if abs(diff) <= half_span:
        angle = (diff + half_span) / daylight_hours * math.pi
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
    daylight_hours: float = 12.0,
) -> dict[str, Any]:
    """构造混合历史年份的 PVGIS 5.3 TMY JSON（原生 UTC）。"""
    missing_utc_indices = missing_utc_indices or set()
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
        ghi = _solar_ghi_for_utc_hour(utc_h, lon_deg=lon, daylight_hours=daylight_hours)

        if dt.month == 12 and dt.day == 31 and dt.hour == 20:
            temp = -9.9
        elif dt.month == 1 and dt.day == 1 and dt.hour == 4:
            temp = 18.8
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

    non_leap_start = datetime(2019, 1, 1, 0, 0)
    for idx in range(8760):
        dt = non_leap_start + timedelta(hours=idx)
        utc_hour = (dt.hour - tz_offset) % 24
        ghi = _solar_ghi_for_utc_hour(utc_hour + minute / 60.0, lon_deg=lon)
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

        if "developer.nlr.gov" in url:
            if self._nsrdb_queue:
                return self._nsrdb_queue.pop(0)
            if self.default_nsrdb_handler is not None:
                return self.default_nsrdb_handler(params)
            return HttpResponse(200, build_mock_nsrdb_csv(), {})

        return HttpResponse(404, "unknown url", {})


class WeatherStandardizerTests(unittest.TestCase):
    def test_pvgis_native_utc_preservation_and_leap_removal(self) -> None:
        payload = build_mock_pvgis_json(lon=120.0, include_leap_day=True)
        points, meta = parse_pvgis_tmy_json(payload)
        self.assertEqual(len(points), 8784)
        self.assertEqual(meta["altitude_m"], 12.5)
        self.assertEqual(meta["irradiance_time_offset_minutes"], 30)

        res = standardize_to_utc_8760(
            points,
            ref_year=2026,
            lon_wgs84=120.0,
            altitude_m=meta["altitude_m"],
            irradiance_time_offset_minutes=meta["irradiance_time_offset_minutes"],
        )
        self.assertEqual(len(res.rows), HOURS_PER_NON_LEAP_YEAR)
        self.assertEqual(res.dropped_leap_hours, 24)
        self.assertEqual(res.interpolated_hours, 0)
        self.assertFalse(res.half_hour_aligned)
        self.assertEqual(res.irradiance_time_offset_minutes, 30)

        # 原生 UTC 时间轴保持不变，不做 UTC+8 环形平移
        self.assertEqual(res.rows[0].timestamp, "2026-01-01T00:00:00+00:00")
        self.assertEqual(res.rows[-1].timestamp, "2026-12-31T23:00:00+00:00")
        self.assertFalse(any("-02-29T" in r.timestamp for r in res.rows))

        # 01-01 04:00 UTC 原位保留在 index=4，12-31 20:00 UTC 原位保留在 index=8756
        self.assertEqual(res.rows[4].timestamp, "2026-01-01T04:00:00+00:00")
        self.assertAlmostEqual(res.rows[4].temp_air, 18.8, places=3)
        self.assertAlmostEqual(res.rows[4].ghi, 800.0, places=3)

        self.assertEqual(res.rows[8756].timestamp, "2026-12-31T20:00:00+00:00")
        self.assertAlmostEqual(res.rows[8756].temp_air, -9.9, places=3)

    def test_nsrdb_half_hour_keeps_native_timestamp_without_interpolation(self) -> None:
        csv_text = build_mock_nsrdb_csv(minute=30, tz_offset=0, elevation=15.0)
        points, meta = parse_nsrdb_himawari_csv(csv_text)
        self.assertEqual(meta["irradiance_time_offset_minutes"], 0)
        raw_total_ghi = sum(p.ghi for p in points)

        res = standardize_to_utc_8760(
            points,
            ref_year=2026,
            lon_wgs84=121.47,
            altitude_m=meta["altitude_m"],
            irradiance_time_offset_minutes=meta["irradiance_time_offset_minutes"],
        )
        self.assertFalse(res.half_hour_aligned)
        self.assertEqual(res.irradiance_time_offset_minutes, 0)
        self.assertEqual(len(res.rows), 8760)
        # 严格保留原生 :30 时间戳而不做插值平滑
        self.assertEqual(res.rows[0].timestamp, "2026-01-01T00:30:00+00:00")
        self.assertEqual(res.rows[-1].timestamp, "2026-12-31T23:30:00+00:00")
        self.assertAlmostEqual(sum(r.ghi for r in res.rows), raw_total_ghi, places=2)

    def test_extreme_east_west_china_longitudes_without_truncation(self) -> None:
        # 1. 新疆喀什 (75.99°E)：夏至昼长 15 小时 -> 北京时间 22:00 CST (14:00 UTC) 仍有有效日照
        kashi_payload = build_mock_pvgis_json(lat=39.4677, lon=75.9897, daylight_hours=15.5)
        kashi_pts, kashi_meta = parse_pvgis_tmy_json(kashi_payload)
        kashi_res = standardize_to_utc_8760(
            kashi_pts,
            ref_year=2026,
            lon_wgs84=75.9897,
            altitude_m=kashi_meta["altitude_m"],
            irradiance_time_offset_minutes=30,
        )
        # 14:00 UTC 对应 22:00 CST，不能被旧 20:00 窗口截断
        self.assertGreater(kashi_res.rows[14].ghi, 50.0)

        # 2. 黑龙江抚远 (134.29°E)：夏至极长昼（含晨光约 16.5h）-> 北京时间 03:00 CST (19:00 UTC) 已有日出日照
        fuyuan_payload = build_mock_pvgis_json(lat=48.3647, lon=134.2947, daylight_hours=16.5)
        fuyuan_pts, fuyuan_meta = parse_pvgis_tmy_json(fuyuan_payload)
        fuyuan_res = standardize_to_utc_8760(
            fuyuan_pts,
            ref_year=2026,
            lon_wgs84=134.2947,
            altitude_m=fuyuan_meta["altitude_m"],
            irradiance_time_offset_minutes=30,
        )
        # 19:00 UTC 对应次日 03:00 CST，不能被旧 06:00 窗口截断
        self.assertGreater(fuyuan_res.rows[19].ghi, 10.0)

    def test_missing_hours_interpolation_and_overflow_rejection(self) -> None:
        payload_ok = build_mock_pvgis_json(missing_utc_indices={10, 11, 12, 100, 101, 102})
        pts_ok, _ = parse_pvgis_tmy_json(payload_ok)
        res_ok = standardize_to_utc_8760(
            pts_ok,
            ref_year=2026,
            lon_wgs84=121.47,
            max_missing_hours=24,
            irradiance_time_offset_minutes=30,
        )
        self.assertEqual(res_ok.interpolated_hours, 6)
        self.assertEqual(len(res_ok.rows), 8760)

        payload_bad = build_mock_pvgis_json(missing_utc_indices=set(range(100, 148)))
        pts_bad, _ = parse_pvgis_tmy_json(payload_bad)
        with self.assertRaises(WeatherDataQualityError):
            standardize_to_utc_8760(pts_bad, ref_year=2026, lon_wgs84=121.47, max_missing_hours=24)

    def test_solar_alignment_guard_rejects_inverted_timezone(self) -> None:
        payload_inverted = build_mock_pvgis_json(invert_day_night=True)
        pts, _ = parse_pvgis_tmy_json(payload_inverted)
        with self.assertRaises(WeatherDataQualityError):
            standardize_to_utc_8760(pts, ref_year=2026, lon_wgs84=121.47, verify_solar_alignment=True)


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
            self.assertEqual(sh_rec.irradiance_time_offset_minutes, 30)
            self.assertTrue(sh_rec.fallback_used)
            self.assertEqual(sh_rec.file_path, "/data/weather/310100_31.2304_121.4737.csv")

            self.assertEqual(ks_rec.status, "READY")
            self.assertEqual(ks_rec.data_source, "PVGIS")
            self.assertFalse(ks_rec.fallback_used)

            nsrdb_calls = [c for c in fetcher.calls if "developer.nlr.gov" in c[0]]
            pvgis_calls = [c for c in fetcher.calls if "re.jrc.ec.europa.eu" in c[0]]
            self.assertEqual(len(nsrdb_calls), 1)
            self.assertEqual(len(pvgis_calls), 2)

            local_csv = Path(sh_rec.local_file_path)
            is_valid, sha = validate_existing_standard_csv(local_csv)
            self.assertTrue(is_valid)
            self.assertEqual(sha, sh_rec.checksum_sha256)

            with open(local_csv, "r", encoding="utf-8", newline="") as fh:
                rows = list(csv.reader(fh))
            self.assertEqual(tuple(rows[0]), STANDARD_CSV_HEADER)
            self.assertEqual(len(rows), 8761)
            self.assertTrue(rows[1][0].endswith("+00:00"))

            prev_call_count = len(fetcher.calls)
            records_cached = await run_batch_download([shanghai, kashi], cfg, fetcher=fetcher)
            self.assertEqual(len(fetcher.calls), prev_call_count)
            self.assertTrue(all(r.attempts == 0 and r.status == "READY" for r in records_cached))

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
        self.assertGreaterEqual(elapsed, 0.25)

    async def test_upgrade_to_nsrdb_skips_west_and_already_nsrdb_preserves_altitude(self) -> None:
        shanghai = RegionSeed("310100", "上海市", "上海市", 31.2304, 121.4737)
        beijing = RegionSeed("110100", "北京市", "北京市", 39.9042, 116.4074)
        kashi = RegionSeed("653101", "新疆维吾尔自治区", "喀什市", 39.4677, 75.9897)

        fetcher_init = FakeHttpFetcher()
        fetcher_init.push_nsrdb_responses(HttpResponse(200, build_mock_nsrdb_csv(lat=beijing.lat, lon=beijing.lon, elevation=53.0), {}))
        with tempfile.TemporaryDirectory() as tmpdir:
            out_dir = Path(tmpdir) / "weather"
            # 1. 先准备初始文件：北京为 NSRDB(alt=53.0)，上海/喀什为 PVGIS
            init_cfg_bj = DownloaderConfig(
                regions_csv=SCRIPT_DIR / "data" / "china_regions_sample.csv",
                output_dir=out_dir,
                nrel_api_key="test-key",
                force_source="nsrdb",
            )
            rec_bj = (await run_batch_download([beijing], init_cfg_bj, fetcher=fetcher_init))[0]
            self.assertEqual(rec_bj.data_source, "NSRDB")
            self.assertEqual(rec_bj.altitude, 53.0)

            init_cfg_pv = DownloaderConfig(
                regions_csv=SCRIPT_DIR / "data" / "china_regions_sample.csv",
                output_dir=out_dir,
                force_source="pvgis",
            )
            fetcher_pv = FakeHttpFetcher()
            rec_sh, rec_ks = await run_batch_download([shanghai, kashi], init_cfg_pv, fetcher=fetcher_pv)
            write_manifest([rec_sh, rec_bj, rec_ks], out_dir)

            # 2. 执行增量升级：仅上海 (>=80°E 且原为 PVGIS) 发起 1 次 developer.nlr.gov 请求；北京/喀什均 0 请求且保留海拔与数据源
            fetcher_up = FakeHttpFetcher()
            fetcher_up.push_nsrdb_responses(
                HttpResponse(200, build_mock_nsrdb_csv(lat=shanghai.lat, lon=shanghai.lon, elevation=13.0), {})
            )
            up_cfg = DownloaderConfig(
                regions_csv=SCRIPT_DIR / "data" / "china_regions_sample.csv",
                output_dir=out_dir,
                nrel_api_key="test-key",
                nrel_email="real-user@company.org",
                upgrade_to_nsrdb=True,
                base_backoff_sec=0.01,
                max_backoff_sec=0.02,
            )
            upgraded = await run_batch_download([shanghai, beijing, kashi], up_cfg, fetcher=fetcher_up)
            up_sh, up_bj, up_ks = upgraded

            self.assertEqual(len(fetcher_up.calls), 1)
            self.assertIn("developer.nlr.gov", fetcher_up.calls[0][0])
            self.assertEqual(up_sh.data_source, "NSRDB")
            self.assertEqual(up_sh.irradiance_time_offset_minutes, 0)
            self.assertEqual(up_sh.altitude, 13.0)

            self.assertEqual(up_bj.attempts, 0)
            self.assertEqual(up_bj.data_source, "NSRDB")
            self.assertEqual(up_bj.altitude, 53.0)
            self.assertEqual(up_bj.irradiance_time_offset_minutes, 0)

            self.assertEqual(up_ks.attempts, 0)
            self.assertEqual(up_ks.data_source, "PVGIS")
            self.assertEqual(up_ks.altitude, rec_ks.altitude)
            self.assertEqual(up_ks.irradiance_time_offset_minutes, 30)

    async def test_upgrade_to_nsrdb_failure_preserves_existing_pvgis(self) -> None:
        shanghai = RegionSeed("310100", "上海市", "上海市", 31.2304, 121.4737)
        with tempfile.TemporaryDirectory() as tmpdir:
            out_dir = Path(tmpdir) / "weather"
            fetcher_pv = FakeHttpFetcher()
            init_cfg = DownloaderConfig(
                regions_csv=SCRIPT_DIR / "data" / "china_regions_sample.csv",
                output_dir=out_dir,
                force_source="pvgis",
            )
            rec_sh = (await run_batch_download([shanghai], init_cfg, fetcher=fetcher_pv))[0]
            write_manifest([rec_sh], out_dir)
            orig_sha = rec_sh.checksum_sha256

            fetcher_fail = FakeHttpFetcher()
            fetcher_fail.push_nsrdb_responses(HttpResponse(400, "outside coverage", {}))
            up_cfg = DownloaderConfig(
                regions_csv=SCRIPT_DIR / "data" / "china_regions_sample.csv",
                output_dir=out_dir,
                nrel_api_key="test-key",
                nrel_email="real-user@company.org",
                upgrade_to_nsrdb=True,
                base_backoff_sec=0.01,
                max_backoff_sec=0.02,
            )
            res = (await run_batch_download([shanghai], up_cfg, fetcher=fetcher_fail))[0]

            nsrdb_calls = [c for c in fetcher_fail.calls if "developer.nlr.gov" in c[0]]
            pvgis_calls = [c for c in fetcher_fail.calls if "re.jrc.ec.europa.eu" in c[0]]
            self.assertEqual(len(nsrdb_calls), 1)
            self.assertEqual(len(pvgis_calls), 0)
            self.assertEqual(res.status, "READY")
            self.assertEqual(res.data_source, "PVGIS")
            self.assertEqual(res.altitude, rec_sh.altitude)
            self.assertTrue(res.fallback_used)
            self.assertEqual(res.checksum_sha256, orig_sha)


if __name__ == "__main__":
    unittest.main(verbosity=2)
