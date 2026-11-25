"""FastAPI + pvlib-python 物理仿真端到端单元测试（覆盖 P0 四项物理纠偏改造）。"""

from __future__ import annotations

import os
import sys
from pathlib import Path

import numpy as np
import pandas as pd
import pvlib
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
    tz: str = "UTC",
    solar_eval_offset_minutes: int = 30,
) -> Path:
    """
    使用 pvlib 真实物理晴空模型生成 2026 年 8760 小时标准 6 列气象 CSV。
    默认写入原生 UTC（+00:00）并按太阳区间中点（+30min）生成对应真实辐照。
    """
    start_str = "2026-01-01 00:00:00"
    times = pd.date_range(start=start_str, periods=8760, freq="1h", tz=tz)
    location = Location(latitude=lat, longitude=lon, tz=tz, altitude=altitude)

    eval_times = times + pd.Timedelta(minutes=solar_eval_offset_minutes)
    clearsky = location.get_clearsky(eval_times, model="ineichen")
    clearsky.index = times

    times_cst = times.tz_convert("Asia/Shanghai")
    day_of_year = times_cst.dayofyear.to_numpy(dtype=float)
    hour_of_day = times_cst.hour.to_numpy(dtype=float)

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
    return _write_clearsky_weather_csv(tmp_path / "shanghai_utc.csv", tz="UTC", solar_eval_offset_minutes=30)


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


def test_health_endpoints_and_pvlib_version(shanghai_weather_csv: Path) -> None:
    client = _build_client(weather_base_dir=shanghai_weather_csv.parent)
    version_parts = tuple(int(p) for p in pvlib.__version__.split(".")[:3])
    assert version_parts >= (0, 16, 1)

    for url in ("/health", "/api/v1/pv/health"):
        resp = client.get(url)
        assert resp.status_code == 200
        body = resp.json()
        assert body["status"] == "ok"
        assert body["service"] == "pv-calc-service"
        assert body["pvlib_version"] == pvlib.__version__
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

    assert abs(sum(monthly) - data["annual_ac_kwh"]) <= 1.0
    assert abs(data["specific_yield_kwh_per_kwp"] - data["annual_ac_kwh"] / 100.0) <= 0.05
    assert abs(data["capacity_factor"] - data["annual_ac_kwh"] / (100.0 * 8760.0)) <= 0.0002
    assert 0.70 <= data["performance_ratio"] <= 0.92

    # 北京时间深夜 (00:00~02:00 CST) 上海无出力
    midnight_powers = [hourly[i] for i in range(8760) if (i % 24) in (0, 1, 2)]
    assert max(midnight_powers) == 0.0

    # 北半球上海夏季(6~8月)发电量显著大于冬季(12~1月)
    assert sum(monthly[5:8]) > (monthly[0] + monthly[11])


def test_backward_compatibility_with_legacy_utc8_csv(tmp_path: Path) -> None:
    utc_csv = _write_clearsky_weather_csv(tmp_path / "sh_utc.csv", tz="UTC", solar_eval_offset_minutes=30)
    legacy_utc8_csv = _write_clearsky_weather_csv(
        tmp_path / "sh_utc8_legacy.csv",
        tz="Asia/Shanghai",
        solar_eval_offset_minutes=30,
    )
    client = _build_client(weather_base_dir=tmp_path)

    r_utc = client.post("/api/v1/pv/simulate", json=_base_payload(utc_csv)).json()
    r_utc8 = client.post("/api/v1/pv/simulate", json=_base_payload(legacy_utc8_csv)).json()

    assert len(r_utc8["hourly_ac_kw"]) == 8760
    assert abs(r_utc8["annual_ac_kwh"] - r_utc["annual_ac_kwh"]) / r_utc["annual_ac_kwh"] < 0.005


def test_east_west_extreme_longitudes_and_cross_year_continuity(tmp_path: Path) -> None:
    """改造 1：校验新疆喀什 (75.99°E) 与黑龙江抚远 (134.29°E) 东西极值经度无日出/日落截断且跨年连续。"""
    kashi_csv = _write_clearsky_weather_csv(
        tmp_path / "kashi.csv",
        lat=39.4677,
        lon=75.9897,
        altitude=1293.0,
        tz="UTC",
        solar_eval_offset_minutes=30,
    )
    fuyuan_csv = _write_clearsky_weather_csv(
        tmp_path / "fuyuan.csv",
        lat=48.3647,
        lon=134.2947,
        altitude=65.0,
        tz="UTC",
        solar_eval_offset_minutes=30,
    )

    client = _build_client(weather_base_dir=tmp_path)
    summer_solstice_day_idx = 171  # 2026-06-21 (第 172 天)

    fuyuan_res = client.post(
        "/api/v1/pv/simulate",
        json=_base_payload(fuyuan_csv, lat=48.3647, lon=134.2947, altitude=65.0, tilt=35.0),
    ).json()
    fuyuan_hourly = fuyuan_res["hourly_ac_kw"]
    # 黑龙江抚远夏至 04:00 CST 天已亮，必须有明显发电出力（无 06:00 截断）
    assert fuyuan_hourly[summer_solstice_day_idx * 24 + 4] > 0.5
    # 跨年 01-01 正午 (11:00 CST) 与 12-31 正午 (11:00 CST) 均连续正常发电
    assert fuyuan_hourly[11] > 10.0
    assert fuyuan_hourly[364 * 24 + 11] > 10.0

    kashi_res = client.post(
        "/api/v1/pv/simulate",
        json=_base_payload(kashi_csv, lat=39.4677, lon=75.9897, altitude=1293.0, tilt=32.0),
    ).json()
    kashi_hourly = kashi_res["hourly_ac_kw"]
    # 新疆喀什夏至 20:00 CST 保留真实有效出力（无 20:00 截断）；21:00 CST 仅余 <1% 微光在默认 1% 启动阈值下截止为 0
    assert kashi_hourly[summer_solstice_day_idx * 24 + 20] > 5.0
    assert kashi_hourly[summer_solstice_day_idx * 24 + 21] == 0.0

    # 关闭启动截止 (inverter_startup_pct=0.0) 后，21:00 CST 微弱临近日落出力仍完整保留（无时间戳截断）
    kashi_no_cutoff = client.post(
        "/api/v1/pv/simulate",
        json=_base_payload(
            kashi_csv,
            lat=39.4677,
            lon=75.9897,
            altitude=1293.0,
            tilt=32.0,
            inverter_startup_pct=0.0,
        ),
    ).json()["hourly_ac_kw"]
    assert kashi_no_cutoff[summer_solstice_day_idx * 24 + 21] > 0.05
    # 跨年 01-01 15:00 CST 与 12-31 15:00 CST（跨 UTC 日界线卷绕槽位）连续正常
    assert kashi_hourly[15] > 10.0
    assert kashi_hourly[364 * 24 + 15] > 10.0


def test_interval_midpoint_solar_offset_alignment(tmp_path: Path) -> None:
    """改造 1：验证 +30min 区间中点太阳位置对齐与未对齐相比在日出/日落和 PR 精度上保持对称一致。"""
    sh_midpoint_csv = _write_clearsky_weather_csv(
        tmp_path / "sh_pvgis_midpoint.csv",
        tz="UTC",
        solar_eval_offset_minutes=30,
    )
    client = _build_client(weather_base_dir=tmp_path)

    aligned = client.post(
        "/api/v1/pv/simulate",
        json=_base_payload(
            sh_midpoint_csv,
            data_source="PVGIS",
            irradiance_time_offset_minutes=30,
            losses_pct=0.0,
        ),
    ).json()
    unaligned = client.post(
        "/api/v1/pv/simulate",
        json=_base_payload(
            sh_midpoint_csv,
            irradiance_time_offset_minutes=0,
            losses_pct=0.0,
        ),
    ).json()

    assert aligned["annual_ac_kwh"] != unaligned["annual_ac_kwh"]
    assert 0.85 <= aligned["performance_ratio"] <= 0.95


def test_perez_driesse_and_ar_diffuse_iam(tmp_path: Path) -> None:
    """改造 2：纯散射主导天气下验证 perez_driesse + marion_diffuse AR(n=1.3) 散射 IAM 生效且不过度衰减。"""
    times = pd.date_range("2026-01-01 00:00:00", periods=8760, freq="1h", tz="UTC")
    loc = Location(latitude=31.2304, longitude=121.4737, tz="UTC", altitude=10.0)
    cs = loc.get_clearsky(times + pd.Timedelta(minutes=30), model="ineichen")
    cs.index = times

    # 构造全阴天散射场景：dni = 0, ghi = dhi = clearsky.ghi * 0.45
    dhi_overcast = np.round(cs["ghi"].to_numpy() * 0.45, 3)
    overcast_csv = tmp_path / "sh_overcast.csv"
    pd.DataFrame(
        {
            "timestamp": [ts.isoformat(timespec="seconds") for ts in times],
            "ghi": dhi_overcast,
            "dni": np.zeros(8760),
            "dhi": dhi_overcast,
            "temp_air": np.full(8760, 25.0),
            "wind_speed": np.full(8760, 2.0),
        }
    ).to_csv(overcast_csv, index=False, encoding="utf-8")

    client = _build_client(weather_base_dir=tmp_path)
    res = client.post(
        "/api/v1/pv/simulate",
        json=_base_payload(overcast_csv, tilt=25.0, losses_pct=0.0, dc_ac_ratio=1.0),
    ).json()

    # 若散射 IAM 生效（n=1.3 时 sky~0.964, ground~0.740），0% 损耗下 PR 应显著低于 0.96（约 0.84~0.93），而非接近无光学损失
    assert 0.80 <= res["performance_ratio"] <= 0.94
    assert res["annual_ac_kwh"] > 0.0


def test_four_mounting_types_and_altitude_pressure_correction(shanghai_weather_csv: Path, tmp_path: Path) -> None:
    """改造 3：验证 5 套热力学安装档位（含半集成架空屋顶 Uc=20）差异与高原气压订正。"""
    client = _build_client(weather_base_dir=tmp_path)

    results_by_mount: dict[str, dict] = {}
    for mount in (
        "open_rack_glass_polymer",
        "open_rack_glass_glass",
        "semi_integrated_rooftop",
        "close_mount_glass_glass",
        "insulated_back_glass_polymer",
    ):
        r = client.post(
            "/api/v1/pv/simulate",
            json=_base_payload(shanghai_weather_csv, mounting_type=mount),
        )
        assert r.status_code == 200
        results_by_mount[mount] = r.json()

    # 严格 5 档有序：地面开架单玻 > 地面开架双玻 > 工商业架空屋顶(Uc=20) > 屋面贴近(<5cm) > 贴面绝热彩钢瓦
    assert (
        results_by_mount["open_rack_glass_polymer"]["annual_ac_kwh"]
        > results_by_mount["open_rack_glass_glass"]["annual_ac_kwh"]
        > results_by_mount["semi_integrated_rooftop"]["annual_ac_kwh"]
        > results_by_mount["close_mount_glass_glass"]["annual_ac_kwh"]
        > results_by_mount["insulated_back_glass_polymer"]["annual_ac_kwh"]
    )
    assert (
        results_by_mount["open_rack_glass_glass"]["performance_ratio"]
        > results_by_mount["semi_integrated_rooftop"]["performance_ratio"]
        > results_by_mount["close_mount_glass_glass"]["performance_ratio"]
    )
    assert (
        results_by_mount["open_rack_glass_polymer"]["performance_ratio"]
        > results_by_mount["insulated_back_glass_polymer"]["performance_ratio"] + 0.015
    )

    # 拉萨高原 (3650m) 高程气压订正调用验证
    lhasa_csv = _write_clearsky_weather_csv(
        tmp_path / "lhasa.csv",
        lat=29.65,
        lon=91.10,
        altitude=3650.0,
        tz="UTC",
        solar_eval_offset_minutes=30,
    )
    lhasa_res = client.post(
        "/api/v1/pv/simulate",
        json=_base_payload(lhasa_csv, lat=29.65, lon=91.10, altitude=3650.0, tilt=28.0),
    )
    assert lhasa_res.status_code == 200
    assert lhasa_res.json()["annual_ac_kwh"] > 140_000.0


def test_gamma_pdc_and_inverter_startup_cutoff(tmp_path: Path, shanghai_weather_csv: Path) -> None:
    """验证自定义功率温度系数 gamma_pdc 与逆变器低功率启动截止阈值生效。"""
    client = _build_client(weather_base_dir=tmp_path)

    res_n = client.post(
        "/api/v1/pv/simulate",
        json=_base_payload(shanghai_weather_csv, mounting_type="semi_integrated_rooftop", gamma_pdc=-0.0030),
    ).json()
    res_perc = client.post(
        "/api/v1/pv/simulate",
        json=_base_payload(shanghai_weather_csv, mounting_type="semi_integrated_rooftop", gamma_pdc=-0.0035),
    ).json()
    res_poly = client.post(
        "/api/v1/pv/simulate",
        json=_base_payload(shanghai_weather_csv, mounting_type="semi_integrated_rooftop", gamma_pdc=-0.0040),
    ).json()
    assert res_n["annual_ac_kwh"] > res_perc["annual_ac_kwh"] > res_poly["annual_ac_kwh"]
    # 7 月高温期差异更显著
    assert res_n["monthly_ac_kwh"][6] > res_perc["monthly_ac_kwh"][6] > res_poly["monthly_ac_kwh"][6]

    # 构造含微光过渡小时的气象文件（包含 0.7% 额定输入附近的弱光段），验证 1.0% 启动阈值消除虚假微弱出力
    df_low = pd.read_csv(shanghai_weather_csv)
    daylight = df_low["ghi"] > 0.0
    times_cst = pd.to_datetime(df_low["timestamp"]).dt.tz_convert("Asia/Shanghai")
    dawn_hours = daylight & (times_cst.dt.hour == 6) & (times_cst.dt.month.isin([4, 5, 6, 7, 8, 9]))
    df_low.loc[dawn_hours, "ghi"] = 11.0
    df_low.loc[dawn_hours, "dni"] = 0.0
    df_low.loc[dawn_hours, "dhi"] = 11.0
    low_csv = tmp_path / "shanghai_low_light.csv"
    df_low.to_csv(low_csv, index=False, encoding="utf-8")

    no_cutoff = client.post(
        "/api/v1/pv/simulate",
        json=_base_payload(low_csv, inverter_startup_pct=0.0),
    ).json()
    with_cutoff = client.post(
        "/api/v1/pv/simulate",
        json=_base_payload(low_csv, inverter_startup_pct=1.0),
    ).json()

    pac0_kw = 100.0 / 1.15
    no_cutoff_pos = [v for v in no_cutoff["hourly_ac_kw"] if v > 0.0]
    with_cutoff_pos = [v for v in with_cutoff["hourly_ac_kw"] if v > 0.0]
    assert min(no_cutoff_pos) < pac0_kw * 0.0025
    assert min(with_cutoff_pos) > pac0_kw * 0.0025
    assert len(with_cutoff_pos) < len(no_cutoff_pos)
    assert abs(with_cutoff["annual_ac_kwh"] - no_cutoff["annual_ac_kwh"]) / no_cutoff["annual_ac_kwh"] < 0.001


def test_waterfall_dc_losses_clipping_ac_losses(shanghai_weather_csv: Path) -> None:
    """改造 4：验证无削峰守恒兼容 + 高容配比下直流前损先于逆变器限发、交流后损后于逆变器限发。"""
    client = _build_client(weather_base_dir=shanghai_weather_csv.parent)

    # 1. 低容配比 (0.8, 无限发) 时：只传 losses_pct=14.0 的自动拆分维持 0.86 总非限发效率（含逆变器二次效率曲线微差 < 0.2%）
    no_clip_0 = client.post(
        "/api/v1/pv/simulate",
        json=_base_payload(shanghai_weather_csv, dc_ac_ratio=0.8, losses_pct=0.0),
    ).json()
    no_clip_14 = client.post(
        "/api/v1/pv/simulate",
        json=_base_payload(shanghai_weather_csv, dc_ac_ratio=0.8, losses_pct=14.0),
    ).json()
    assert abs((no_clip_14["annual_ac_kwh"] / no_clip_0["annual_ac_kwh"]) - 0.86) < 0.002

    no_clip_ac_only_14 = client.post(
        "/api/v1/pv/simulate",
        json=_base_payload(shanghai_weather_csv, dc_ac_ratio=0.8, dc_losses_pct=0.0, ac_losses_pct=14.0),
    ).json()
    assert abs((no_clip_ac_only_14["annual_ac_kwh"] / no_clip_0["annual_ac_kwh"]) - 0.86) < 1e-4

    # 2. 高容配比 (dc_ac_ratio=2.0 -> 100kWp 配 50kW 逆变器)：
    # 直流前损 10%、交流后损 4% -> 削峰上限应为 50 * (1 - 0.04) = 48.0 kW（而非 50 * 0.86 = 43.0 kW）
    clipped_dc_first = client.post(
        "/api/v1/pv/simulate",
        json=_base_payload(
            shanghai_weather_csv,
            capacity_kw=100.0,
            dc_ac_ratio=2.0,
            dc_losses_pct=10.0,
            ac_losses_pct=4.0,
        ),
    ).json()
    peak_kw = max(clipped_dc_first["hourly_ac_kw"])
    assert 47.9 <= peak_kw <= 48.0001

    # 同等非限发总损耗 14% (0.90 * 0.955556 ≈ 0.86 vs 1.0 * 0.86)：
    # 直流先扣 10% 再限发，比直流 0% 先限发再在交流扣 14% 减少削峰浪费，年发电量必须更高
    clipped_ac_only = client.post(
        "/api/v1/pv/simulate",
        json=_base_payload(
            shanghai_weather_csv,
            capacity_kw=100.0,
            dc_ac_ratio=2.0,
            dc_losses_pct=0.0,
            ac_losses_pct=14.0,
        ),
    ).json()
    assert clipped_dc_first["annual_ac_kwh"] > clipped_ac_only["annual_ac_kwh"]


def test_compass_azimuth_convention(shanghai_weather_csv: Path) -> None:
    """校验全系统罗盘角口径：0=正北, 90=正东, 180=正南, 270=正西。"""
    client = _build_client(weather_base_dir=shanghai_weather_csv.parent)

    south = client.post("/api/v1/pv/simulate", json=_base_payload(shanghai_weather_csv, tilt=30.0, azimuth=180.0)).json()
    north_0 = client.post("/api/v1/pv/simulate", json=_base_payload(shanghai_weather_csv, tilt=30.0, azimuth=0.0)).json()
    north_360 = client.post("/api/v1/pv/simulate", json=_base_payload(shanghai_weather_csv, tilt=30.0, azimuth=360.0)).json()
    east = client.post("/api/v1/pv/simulate", json=_base_payload(shanghai_weather_csv, tilt=30.0, azimuth=90.0)).json()
    west = client.post("/api/v1/pv/simulate", json=_base_payload(shanghai_weather_csv, tilt=30.0, azimuth=270.0)).json()

    assert south["annual_ac_kwh"] > north_0["annual_ac_kwh"] * 1.4
    assert north_0["annual_ac_kwh"] == north_360["annual_ac_kwh"]

    day_offset = 171 * 24
    assert east["hourly_ac_kw"][day_offset + 9] > west["hourly_ac_kw"][day_offset + 9] * 1.25
    assert west["hourly_ac_kw"][day_offset + 15] > east["hourly_ac_kw"][day_offset + 15] * 1.25


def test_weather_cache_and_mtime_invalidation(shanghai_weather_csv: Path) -> None:
    client = _build_client(weather_base_dir=shanghai_weather_csv.parent, cache_max=8)
    assert client.get("/health").json()["cache_entries"] == 0

    r1 = client.post("/api/v1/pv/simulate", json=_base_payload(shanghai_weather_csv))
    assert r1.status_code == 200
    assert client.get("/health").json()["cache_entries"] == 1

    r2 = client.post("/api/v1/pv/simulate", json=_base_payload(shanghai_weather_csv, tilt=30.0))
    assert r2.status_code == 200
    assert client.get("/health").json()["cache_entries"] == 1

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

    traversal_path = allowed_dir / ".." / shanghai_weather_csv.name
    resp_403 = client.post("/api/v1/pv/simulate", json=_base_payload(traversal_path))
    assert resp_403.status_code == 403
    assert resp_403.json()["code"] == "WEATHER_PATH_NOT_ALLOWED"

    resp_404 = client.post("/api/v1/pv/simulate", json=_base_payload(allowed_dir / "missing.csv"))
    assert resp_404.status_code == 404
    assert resp_404.json()["code"] == "WEATHER_FILE_NOT_FOUND"

    bad_rows_csv = allowed_dir / "bad_rows.csv"
    pd.read_csv(inside_csv).head(100).to_csv(bad_rows_csv, index=False)
    assert client.post("/api/v1/pv/simulate", json=_base_payload(bad_rows_csv)).status_code == 422

    no_tz_csv = allowed_dir / "no_tz.csv"
    df_no_tz = pd.read_csv(inside_csv)
    df_no_tz["timestamp"] = df_no_tz["timestamp"].str.replace("+00:00", "", regex=False)
    df_no_tz.to_csv(no_tz_csv, index=False)
    assert client.post("/api/v1/pv/simulate", json=_base_payload(no_tz_csv)).status_code == 422

    nan_csv = allowed_dir / "nan.csv"
    df_nan = pd.read_csv(inside_csv)
    df_nan.loc[10, "ghi"] = np.nan
    df_nan.to_csv(nan_csv, index=False)
    assert client.post("/api/v1/pv/simulate", json=_base_payload(nan_csv)).status_code == 422

    for invalid_override in (
        {"capacity_kw": 0.0},
        {"tilt": 95.0},
        {"azimuth": 400.0},
        {"losses_pct": 100.0},
        {"lat": 91.0},
        {"mounting_type": "invalid_mount"},
        {"dc_losses_pct": 55.0},
        {"ac_losses_pct": 35.0},
        {"gamma_pdc": 0.003},
        {"gamma_pdc": -0.35},
        {"inverter_startup_pct": -0.1},
        {"inverter_startup_pct": 6.0},
    ):
        assert client.post("/api/v1/pv/simulate", json=_base_payload(inside_csv, **invalid_override)).status_code == 422


def test_pvgis_hour_start_dni_corruption_and_sunrise_repair(tmp_path: Path) -> None:
    """回归测试：构造复现 PVGIS 5.3 TMY 上游 HH:00 截断与反算 DNI 污染的数据，验证日出平滑与正午对称修复。"""
    lat, lon, alt = 39.4985, 106.6423, 1213.0
    times = pd.date_range(start="2026-01-01 00:00:00", periods=8760, freq="1h", tz="UTC")
    loc = Location(latitude=lat, longitude=lon, tz="UTC", altitude=alt)
    pres = float(pvlib.atmosphere.alt2pres(alt))

    sol_start = loc.get_solarposition(times, pressure=pres)
    elev_start = sol_start["apparent_elevation"].to_numpy()
    cosz_start = np.cos(np.radians(sol_start["apparent_zenith"].to_numpy())).clip(min=0.01)

    ghi_avg = np.zeros(8760, dtype=float)
    dhi_avg = np.zeros(8760, dtype=float)
    for mins in (6, 18, 30, 42, 54):
        cs = loc.get_clearsky(times + pd.Timedelta(minutes=mins), model="ineichen")
        ghi_avg += cs["ghi"].to_numpy(dtype=float) / 5.0
        dhi_avg += cs["dhi"].to_numpy(dtype=float) / 5.0

    # 以 11-20 08:00 CST (00:00 UTC) 作为直射截断边界（令 11-19 刚刚跨过阈值、11-20 恰好跌破阈值）
    nov20_idx = times.get_loc(pd.Timestamp("2026-11-20 00:00:00+00:00"))
    beam_cutoff_deg = float(elev_start[nov20_idx]) + 0.05

    ghi_corr = ghi_avg.copy()
    dhi_corr = dhi_avg.copy()
    dni_corr = np.zeros(8760, dtype=float)

    zero_mask = elev_start <= 0.5
    clip_mask = (elev_start > 0.5) & (elev_start <= beam_cutoff_deg)
    open_mask = elev_start > beam_cutoff_deg

    ghi_corr[zero_mask] = 0.0
    dhi_corr[zero_mask] = 0.0
    dni_corr[clip_mask] = 0.0
    ghi_corr[clip_mask] = dhi_corr[clip_mask]
    dni_corr[open_mask] = np.clip((ghi_corr[open_mask] - dhi_corr[open_mask]) / cosz_start[open_mask], 0.0, 1400.0)

    times_cst = times.tz_convert("Asia/Shanghai")
    doy = times_cst.dayofyear.to_numpy(dtype=float)
    temp_air = 10.0 + 14.0 * np.sin(2.0 * np.pi * (doy - 105.0) / 365.0)

    csv_path = tmp_path / "wuhai_pvgis_corrupted.csv"
    pd.DataFrame(
        {
            "timestamp": [ts.isoformat(timespec="seconds") for ts in times],
            "ghi": np.round(ghi_corr, 3),
            "dni": np.round(dni_corr, 3),
            "dhi": np.round(dhi_corr, 3),
            "temp_air": np.round(temp_air, 3),
            "wind_speed": np.full(8760, 2.0),
        }
    ).to_csv(csv_path, index=False, encoding="utf-8")

    client = _build_client(weather_base_dir=tmp_path)
    resp = client.post(
        "/api/v1/pv/simulate",
        json={
            "lat": lat,
            "lon": lon,
            "altitude": alt,
            "capacity_kw": 187.0,
            "tilt": 25.0,
            "azimuth": 180.0,
            "losses_pct": 14.0,
            "dc_ac_ratio": 1.15,
            "mounting_type": "close_mount_glass_glass",
            "data_source": "PVGIS",
            "irradiance_time_offset_minutes": 30,
            "weather_file_path": str(csv_path),
        },
    )
    assert resp.status_code == 200
    hourly = np.array(resp.json()["hourly_ac_kw"], dtype=float)

    prev = np.concatenate([[0.0], hourly[:-1]])
    sunrise_vals = hourly[(prev == 0.0) & (hourly > 0.0)]
    assert len(sunrise_vals) >= 360
    # 默认 1% 启动阈值会截掉 11-03 07:00 CST (<1%) 的微弱首小时，使 08:00 CST (~40.3 kW) 成为首个非零小时；仍远低于 60-90 kW 断崖跳变
    assert int((sunrise_vals > 45.0).sum()) == 0

    # 关闭启动截止阈值后，验证微弱首小时保留且所有日出首小时 <= 40 kW（无断崖回归）
    resp_no_cutoff = client.post(
        "/api/v1/pv/simulate",
        json={
            "lat": lat,
            "lon": lon,
            "altitude": alt,
            "capacity_kw": 187.0,
            "tilt": 25.0,
            "azimuth": 180.0,
            "losses_pct": 14.0,
            "dc_ac_ratio": 1.15,
            "mounting_type": "close_mount_glass_glass",
            "data_source": "PVGIS",
            "irradiance_time_offset_minutes": 30,
            "inverter_startup_pct": 0.0,
            "weather_file_path": str(csv_path),
        },
    )
    assert resp_no_cutoff.status_code == 200
    hourly_nc = np.array(resp_no_cutoff.json()["hourly_ac_kw"], dtype=float)
    prev_nc = np.concatenate([[0.0], hourly_nc[:-1]])
    sunrise_nc = hourly_nc[(prev_nc == 0.0) & (hourly_nc > 0.0)]
    assert int((sunrise_nc > 40.0).sum()) == 0

    cst_index = pd.date_range("2026-01-01 00:00:00", periods=8760, freq="1h", tz="Asia/Shanghai")
    s_cst = pd.Series(hourly, index=cst_index)
    nov19_08 = float(s_cst.loc["2026-11-19 08:00:00+08:00"])
    nov20_08 = float(s_cst.loc["2026-11-20 08:00:00+08:00"])
    nov19_16 = float(s_cst.loc["2026-11-19 16:00:00+08:00"])
    assert nov19_08 > 10.0 and nov20_08 > 10.0
    assert abs(nov19_08 - nov20_08) < 5.0
    assert nov19_16 > nov19_08

    # 校验 12 个月 10-14 时抛物线拟合午间峰值与乌海真太阳正午的平均误差 <= 8 分钟
    mid_doys = [15, 45, 74, 105, 135, 166, 196, 227, 258, 288, 319, 349]
    peak_errs_min = []
    for month_idx, d_num in enumerate(mid_doys, start=1):
        b_eq = np.radians(360.0 * (d_num - 81.0) / 365.0)
        eot = 9.87 * np.sin(2.0 * b_eq) - 7.53 * np.cos(b_eq) - 1.5 * np.sin(b_eq)
        solar_noon_bjt = 12.0 + (120.0 - lon) * 4.0 / 60.0 - eot / 60.0
        hrs = np.array([10, 11, 12, 13, 14], dtype=float)
        m_df = s_cst[s_cst.index.month == month_idx]
        p95_hrs = [float(m_df[m_df.index.hour == int(h)].quantile(0.95)) for h in hrs]
        coef = np.polyfit(hrs, p95_hrs, 2)
        pk_idx = -coef[1] / (2.0 * coef[0])
        peak_errs_min.append((pk_idx + 0.5 - solar_noon_bjt) * 60.0)
    assert abs(float(np.mean(peak_errs_min))) <= 8.0


def test_pvgis_repair_preserves_daytime_dhi_without_erbs_distortion(tmp_path: Path) -> None:
    """回归测试：干燥高原晴天 (低散射比 ~0.14) 下 PVGIS 相位修复必须保留正常白天原始 DHI，避免 Erbs 虚增极早晚散射与压低两肩直射。"""
    lat, lon, alt = 40.7262, 111.7175, 1055.0
    times = pd.date_range(start="2026-01-01 00:00:00", periods=8760, freq="1h", tz="UTC")
    loc = Location(latitude=lat, longitude=lon, tz="UTC", altitude=alt)
    pres = float(pvlib.atmosphere.alt2pres(alt))

    sol_start = loc.get_solarposition(times, pressure=pres)
    sol_mid = loc.get_solarposition(times + pd.Timedelta(minutes=30), pressure=pres)
    elev_start = sol_start["apparent_elevation"].to_numpy()
    cosz_start = np.cos(np.radians(sol_start["apparent_zenith"].to_numpy())).clip(min=0.01)

    cs_mid = loc.get_clearsky(times + pd.Timedelta(minutes=30), model="ineichen")
    ghi_true = cs_mid["ghi"].to_numpy(dtype=float)
    dni_true = cs_mid["dni"].to_numpy(dtype=float)
    dhi_true = cs_mid["dhi"].to_numpy(dtype=float)

    times_cst = times.tz_convert("Asia/Shanghai")
    doy = times_cst.dayofyear.to_numpy(dtype=float)
    temp_air = 8.0 + 16.0 * np.sin(2.0 * np.pi * (doy - 105.0) / 365.0)

    truth_csv = tmp_path / "hohhot_truth_mid.csv"
    pd.DataFrame(
        {
            "timestamp": [ts.isoformat(timespec="seconds") for ts in times],
            "ghi": np.round(ghi_true, 3),
            "dni": np.round(dni_true, 3),
            "dhi": np.round(dhi_true, 3),
            "temp_air": np.round(temp_air, 3),
            "wind_speed": np.full(8760, 2.5),
        }
    ).to_csv(truth_csv, index=False, encoding="utf-8")

    # 构造带 PVGIS 上游 HH:00 截断与反算污染的同一晴空气象序列（保留物理真实 GHI 与 DHI）
    ghi_corr = ghi_true.copy()
    dhi_corr = dhi_true.copy()
    dni_corr = np.zeros(8760, dtype=float)
    zero_mask = elev_start <= 0.5
    clip_mask = (elev_start > 0.5) & (elev_start <= 2.0)
    open_mask = elev_start > 2.0
    ghi_corr[zero_mask] = 0.0
    dhi_corr[zero_mask] = 0.0
    dni_corr[clip_mask] = 0.0
    ghi_corr[clip_mask] = dhi_corr[clip_mask]
    dni_corr[open_mask] = np.clip((ghi_corr[open_mask] - dhi_corr[open_mask]) / cosz_start[open_mask], 0.0, 1400.0)

    corrupted_csv = tmp_path / "hohhot_pvgis_corrupted.csv"
    pd.DataFrame(
        {
            "timestamp": [ts.isoformat(timespec="seconds") for ts in times],
            "ghi": np.round(ghi_corr, 3),
            "dni": np.round(dni_corr, 3),
            "dhi": np.round(dhi_corr, 3),
            "temp_air": np.round(temp_air, 3),
            "wind_speed": np.full(8760, 2.5),
        }
    ).to_csv(corrupted_csv, index=False, encoding="utf-8")

    client = _build_client(weather_base_dir=tmp_path)
    common = {
        "lat": lat,
        "lon": lon,
        "altitude": alt,
        "capacity_kw": 304.0,
        "tilt": 35.0,
        "azimuth": 180.0,
        "losses_pct": 14.0,
        "dc_ac_ratio": 1.15,
        "mounting_type": "semi_integrated_rooftop",
        "data_source": "PVGIS",
        "irradiance_time_offset_minutes": 30,
    }
    res_truth = client.post("/api/v1/pv/simulate", json={**common, "weather_file_path": str(truth_csv)}).json()
    res_repaired = client.post("/api/v1/pv/simulate", json={**common, "weather_file_path": str(corrupted_csv)}).json()

    cst_idx = pd.date_range("2026-01-01 00:00:00", periods=8760, freq="1h", tz="Asia/Shanghai")
    s_truth = pd.Series(res_truth["hourly_ac_kw"], index=cst_idx)
    s_rep = pd.Series(res_repaired["hourly_ac_kw"], index=cst_idx)

    # 1. 默认 1% 启动阈值下校验：夏季极早晚 06:00（太阳在组件背面，仅吃散射）及两肩 08/09/16/17/18 时均与真值误差 < 3%
    for ts_str in (
        "2026-06-21 06:00:00+08:00",
        "2026-07-15 06:00:00+08:00",
        "2026-07-15 08:00:00+08:00",
        "2026-07-15 09:00:00+08:00",
        "2026-07-15 16:00:00+08:00",
        "2026-07-15 17:00:00+08:00",
        "2026-07-15 18:00:00+08:00",
    ):
        t_val = float(s_truth.loc[ts_str])
        r_val = float(s_rep.loc[ts_str])
        assert t_val > 1.0
        assert abs(r_val - t_val) / t_val < 0.03

    # 2. 关闭启动截止后额外校验夏至傍晚 19:00（太阳在组件背面，AOI > 90°）无 Erbs 虚增散射翘尾
    res_truth_nc = client.post(
        "/api/v1/pv/simulate",
        json={**common, "inverter_startup_pct": 0.0, "weather_file_path": str(truth_csv)},
    ).json()
    res_rep_nc = client.post(
        "/api/v1/pv/simulate",
        json={**common, "inverter_startup_pct": 0.0, "weather_file_path": str(corrupted_csv)},
    ).json()
    s_truth_nc = pd.Series(res_truth_nc["hourly_ac_kw"], index=cst_idx)
    s_rep_nc = pd.Series(res_rep_nc["hourly_ac_kw"], index=cst_idx)
    t_19 = float(s_truth_nc.loc["2026-06-21 19:00:00+08:00"])
    r_19 = float(s_rep_nc.loc["2026-06-21 19:00:00+08:00"])
    assert t_19 > 0.5
    assert abs(r_19 - t_19) / t_19 < 0.03
