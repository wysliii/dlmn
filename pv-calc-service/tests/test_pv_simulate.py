"""FastAPI + pvlib-python 物理仿真端到端单元测试（基于真实 pvlib 晴空辐照与 ModelChain）。"""

from __future__ import annotations

import os
import sys
from pathlib import Path

import numpy as np
import pandas as pd
import pytest
from fastapi.testclient import TestClient
from pvlib.location import Location

SERVICE_ROOT = Path(__file__).resolve().parents[1]
if str(SERVICE_ROOT) not in sys.path:
    sys.path.insert(0, str(SERVICE_ROOT))

from app.config import ServiceSettings  # noqa: E402
from app.main import create_app  # noqa: E402


def _write_clearsky_weather_csv(
    csv_path: Path,
    *,
    lat: float = 31.2304,
    lon: float = 121.4737,
    altitude: float = 10.0,
) -> Path:
    """使用 pvlib 真实物理晴空模型生成上海 2026 年 8760 小时 UTC+8 标准 6 列气象 CSV。"""
    times = pd.date_range(
        start="2026-01-01 00:00:00",
        periods=8760,
        freq="1h",
        tz="Asia/Shanghai",
    )
    location = Location(latitude=lat, longitude=lon, tz="Asia/Shanghai", altitude=altitude)
    clearsky = location.get_clearsky(times, model="ineichen")

    hours_of_year = np.arange(8760, dtype=float)
    hour_of_day = hours_of_year % 24.0
    day_of_year = hours_of_year // 24.0
    temp_air = (
        16.0
        + 11.0 * np.sin(2.0 * np.pi * (day_of_year - 105.0) / 365.0)
        + 4.5 * np.sin(2.0 * np.pi * (hour_of_day - 9.0) / 24.0)
    )
    wind_speed = 2.8 + 0.8 * np.sin(2.0 * np.pi * hour_of_day / 24.0)

    df = pd.DataFrame(
        {
            "timestamp": [ts.isoformat(timespec="seconds") for ts in times],
            "ghi": np.round(clearsky["ghi"].to_numpy(), 3),
            "dni": np.round(clearsky["dni"].to_numpy(), 3),
            "dhi": np.round(clearsky["dhi"].to_numpy(), 3),
            "temp_air": np.round(temp_air, 3),
            "wind_speed": np.round(wind_speed, 3),
        }
    )
    csv_path.parent.mkdir(parents=True, exist_ok=True)
    df.to_csv(csv_path, index=False, encoding="utf-8")
    return csv_path


@pytest.fixture()
def shanghai_weather_csv(tmp_path: Path) -> Path:
    return _write_clearsky_weather_csv(tmp_path / "shanghai_31.23_121.47.csv")


def _build_client(weather_base_dir: Path | None = None, cache_max: int = 64) -> TestClient:
    settings = ServiceSettings(
        weather_base_dir=weather_base_dir,
        weather_cache_max_entries=cache_max,
    )
    return TestClient(create_app(settings))


def _base_payload(weather_path: Path, **overrides: object) -> dict[str, object]:
    payload: dict[str, object] = {
        "lat": 31.2304,
        "lon": 121.4737,
        "altitude": 10.0,
        "capacity_kw": 100.0,
        "tilt": 25.0,
        "azimuth": 180.0,
        "losses_pct": 14.0,
        "dc_ac_ratio": 1.15,
        "weather_file_path": str(weather_path),
    }
    payload.update(overrides)
    return payload


def test_health_endpoints(shanghai_weather_csv: Path) -> None:
    client = _build_client(weather_base_dir=shanghai_weather_csv.parent)
    for url in ("/health", "/api/v1/pv/health"):
        resp = client.get(url)
        assert resp.status_code == 200
        body = resp.json()
        assert body["status"] == "ok"
        assert body["service"] == "pv-calc-service"
        assert body["pvlib_version"]
        assert body["cache_entries"] == 0


def test_simulate_shanghai_contract_and_physics(shanghai_weather_csv: Path) -> None:
    client = _build_client(weather_base_dir=shanghai_weather_csv.parent)
    resp = client.post("/api/v1/pv/simulate", json=_base_payload(shanghai_weather_csv))
    assert resp.status_code == 200
    data = resp.json()

    expected_keys = {
        "annual_ac_kwh",
        "specific_yield_kwh_per_kwp",
        "performance_ratio",
        "capacity_factor",
        "monthly_ac_kwh",
        "hourly_ac_kw",
    }
    assert set(data.keys()) == expected_keys

    monthly = data["monthly_ac_kwh"]
    hourly = data["hourly_ac_kw"]
    assert len(monthly) == 12
    assert len(hourly) == 8760
    assert all(v >= 0.0 for v in monthly)
    assert all(v >= 0.0 for v in hourly)

    # 月度累计与全年总发电量一致
    assert abs(sum(monthly) - data["annual_ac_kwh"]) <= 1.0
    # 单位装机与容量因子数学一致
    assert abs(data["specific_yield_kwh_per_kwp"] - data["annual_ac_kwh"] / 100.0) <= 0.05
    assert abs(data["capacity_factor"] - data["annual_ac_kwh"] / (100.0 * 8760.0)) <= 0.0002
    # 物理性能比 PR 合理区间
    assert 0.70 <= data["performance_ratio"] <= 0.90

    # 北京时间深夜 (00:00~03:00 CST) 必须无出力
    midnight_powers = [hourly[i] for i in range(8760) if (i % 24) in (0, 1, 2, 3)]
    assert max(midnight_powers) == 0.0

    # 北半球上海夏季(6~8月)发电量显著大于冬季(12~1月)
    assert sum(monthly[5:8]) > (monthly[0] + monthly[11])


def test_losses_pct_applied_once_without_double_counting(shanghai_weather_csv: Path) -> None:
    client = _build_client(weather_base_dir=shanghai_weather_csv.parent)

    resp_0 = client.post("/api/v1/pv/simulate", json=_base_payload(shanghai_weather_csv, losses_pct=0.0))
    resp_14 = client.post("/api/v1/pv/simulate", json=_base_payload(shanghai_weather_csv, losses_pct=14.0))
    resp_25 = client.post("/api/v1/pv/simulate", json=_base_payload(shanghai_weather_csv, losses_pct=25.0))
    assert resp_0.status_code == 200
    assert resp_14.status_code == 200
    assert resp_25.status_code == 200

    d0 = resp_0.json()
    d14 = resp_14.json()
    d25 = resp_25.json()

    assert abs((d14["annual_ac_kwh"] / d0["annual_ac_kwh"]) - 0.86) < 1e-4
    assert abs((d25["annual_ac_kwh"] / d0["annual_ac_kwh"]) - 0.75) < 1e-4
    # 0% 损耗下仅含温度、AOI 与逆变器曲线损耗，PR 应高于 0.85，证明未与 pvlib 默认 14% 损耗重复叠加
    assert d0["performance_ratio"] > 0.85


def test_compass_azimuth_convention(shanghai_weather_csv: Path) -> None:
    """校验全系统罗盘角口径：0=正北, 90=正东, 180=正南, 270=正西。"""
    client = _build_client(weather_base_dir=shanghai_weather_csv.parent)

    south = client.post("/api/v1/pv/simulate", json=_base_payload(shanghai_weather_csv, tilt=30.0, azimuth=180.0)).json()
    north_0 = client.post("/api/v1/pv/simulate", json=_base_payload(shanghai_weather_csv, tilt=30.0, azimuth=0.0)).json()
    north_360 = client.post("/api/v1/pv/simulate", json=_base_payload(shanghai_weather_csv, tilt=30.0, azimuth=360.0)).json()
    east = client.post("/api/v1/pv/simulate", json=_base_payload(shanghai_weather_csv, tilt=30.0, azimuth=90.0)).json()
    west = client.post("/api/v1/pv/simulate", json=_base_payload(shanghai_weather_csv, tilt=30.0, azimuth=270.0)).json()

    # 北半球正南倾角发电量明显高于正北
    assert south["annual_ac_kwh"] > north_0["annual_ac_kwh"] * 1.4
    assert north_0["annual_ac_kwh"] == north_360["annual_ac_kwh"]

    # 选夏至日附近(第 172 天)上午 09:00 CST 与下午 15:00 CST 校验东西方位角方向正确
    day_offset = 172 * 24
    assert east["hourly_ac_kw"][day_offset + 9] > west["hourly_ac_kw"][day_offset + 9] * 1.25
    assert west["hourly_ac_kw"][day_offset + 15] > east["hourly_ac_kw"][day_offset + 15] * 1.25


def test_dc_ac_ratio_inverter_clipping(shanghai_weather_csv: Path) -> None:
    """校验容配比 dc_ac_ratio 增大时逆变器交流侧限发削峰生效。"""
    client = _build_client(weather_base_dir=shanghai_weather_csv.parent)

    res_1_0 = client.post(
        "/api/v1/pv/simulate",
        json=_base_payload(shanghai_weather_csv, capacity_kw=100.0, losses_pct=0.0, dc_ac_ratio=1.0),
    ).json()
    res_2_0 = client.post(
        "/api/v1/pv/simulate",
        json=_base_payload(shanghai_weather_csv, capacity_kw=100.0, losses_pct=0.0, dc_ac_ratio=2.0),
    ).json()

    peak_1_0 = max(res_1_0["hourly_ac_kw"])
    peak_2_0 = max(res_2_0["hourly_ac_kw"])
    assert peak_1_0 > 70.0
    assert peak_2_0 <= 50.0001
    assert res_2_0["annual_ac_kwh"] < res_1_0["annual_ac_kwh"]


def test_weather_cache_and_mtime_invalidation(shanghai_weather_csv: Path) -> None:
    client = _build_client(weather_base_dir=shanghai_weather_csv.parent, cache_max=8)
    assert client.get("/health").json()["cache_entries"] == 0

    r1 = client.post("/api/v1/pv/simulate", json=_base_payload(shanghai_weather_csv))
    assert r1.status_code == 200
    assert client.get("/health").json()["cache_entries"] == 1

    # 二次相同文件请求命中缓存，条数保持为 1
    r2 = client.post("/api/v1/pv/simulate", json=_base_payload(shanghai_weather_csv, tilt=30.0))
    assert r2.status_code == 200
    assert client.get("/health").json()["cache_entries"] == 1

    # 更新气象文件并推进 mtime，应自动失效重读并更新缓存条目
    stat_before = shanghai_weather_csv.stat()
    df = pd.read_csv(shanghai_weather_csv)
    df["ghi"] = df["ghi"] * 0.5
    df["dni"] = df["dni"] * 0.5
    df["dhi"] = df["dhi"] * 0.5
    df.to_csv(shanghai_weather_csv, index=False, encoding="utf-8")
    os.utime(shanghai_weather_csv, ns=(stat_before.st_atime_ns, stat_before.st_mtime_ns + 5_000_000_000))

    r3 = client.post("/api/v1/pv/simulate", json=_base_payload(shanghai_weather_csv))
    assert r3.status_code == 200
    assert r3.json()["annual_ac_kwh"] < r1.json()["annual_ac_kwh"] * 0.65
    assert client.get("/health").json()["cache_entries"] == 2


def test_security_path_traversal_and_error_codes(tmp_path: Path, shanghai_weather_csv: Path) -> None:
    allowed_dir = tmp_path / "allowed"
    allowed_dir.mkdir()
    inside_csv = _write_clearsky_weather_csv(allowed_dir / "inside.csv")

    client = _build_client(weather_base_dir=allowed_dir)

    # 1. 目录穿越拒绝 (403)
    traversal_path = allowed_dir / ".." / shanghai_weather_csv.name
    resp_403 = client.post("/api/v1/pv/simulate", json=_base_payload(traversal_path))
    assert resp_403.status_code == 403
    assert resp_403.json()["code"] == "WEATHER_PATH_NOT_ALLOWED"

    # 2. 不存在的 CSV (404)
    resp_404 = client.post("/api/v1/pv/simulate", json=_base_payload(allowed_dir / "missing.csv"))
    assert resp_404.status_code == 404
    assert resp_404.json()["code"] == "WEATHER_FILE_NOT_FOUND"

    # 3. 截断为 100 行的非 8760 文件 (422)
    bad_rows_csv = allowed_dir / "bad_rows.csv"
    pd.read_csv(inside_csv).head(100).to_csv(bad_rows_csv, index=False)
    resp_bad_rows = client.post("/api/v1/pv/simulate", json=_base_payload(bad_rows_csv))
    assert resp_bad_rows.status_code == 422
    assert resp_bad_rows.json()["code"] == "INVALID_WEATHER_FILE"

    # 4. 无时区信息的时间戳文件 (422)
    no_tz_csv = allowed_dir / "no_tz.csv"
    df_no_tz = pd.read_csv(inside_csv)
    df_no_tz["timestamp"] = df_no_tz["timestamp"].str.replace("+08:00", "", regex=False)
    df_no_tz.to_csv(no_tz_csv, index=False)
    resp_no_tz = client.post("/api/v1/pv/simulate", json=_base_payload(no_tz_csv))
    assert resp_no_tz.status_code == 422
    assert resp_no_tz.json()["code"] == "INVALID_WEATHER_FILE"

    # 5. 含 NaN 的坏文件 (422)
    nan_csv = allowed_dir / "nan.csv"
    df_nan = pd.read_csv(inside_csv)
    df_nan.loc[10, "ghi"] = np.nan
    df_nan.to_csv(nan_csv, index=False)
    resp_nan = client.post("/api/v1/pv/simulate", json=_base_payload(nan_csv))
    assert resp_nan.status_code == 422
    assert resp_nan.json()["code"] == "INVALID_WEATHER_FILE"

    # 6. 非法请求体字段校验 (422)
    for invalid_override in (
        {"capacity_kw": 0.0},
        {"tilt": 95.0},
        {"azimuth": 400.0},
        {"losses_pct": 100.0},
        {"lat": 91.0},
    ):
        resp_invalid = client.post("/api/v1/pv/simulate", json=_base_payload(inside_csv, **invalid_override))
        assert resp_invalid.status_code == 422
