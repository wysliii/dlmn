"""基于 pvlib-python 的光伏物理仿真计算引擎（P0 物理精度纠偏版）。"""

from __future__ import annotations

import pandas as pd
import pvlib
from pvlib.location import Location
from pvlib.modelchain import ModelChain
from pvlib.pvsystem import PVSystem
from pvlib.temperature import TEMPERATURE_MODEL_PARAMETERS

from app.config import ServiceSettings
from app.schemas import PVSimulateRequest, PVSimulateResponse

AR_GLASS_REFRACTIVE_INDEX = 1.3
DEFAULT_ALBEDO = 0.25


def resolve_time_offset_minutes(req: PVSimulateRequest, weather_df: pd.DataFrame) -> int:
    """
    解析太阳位置区间中点偏移分钟数：
    1. 若请求显式传入 irradiance_time_offset_minutes，直接使用；
    2. 否则依据 data_source 推断：NSRDB -> 0 分钟，PVGIS -> +30 分钟；
    3. 均未传时，若时间索引本身为半点（minute != 0）返回 0，否则默认 +30 分钟（适配 PVGIS ERA5）。
    """
    if req.irradiance_time_offset_minutes is not None:
        return int(req.irradiance_time_offset_minutes)
    if req.data_source == "NSRDB":
        return 0
    if req.data_source == "PVGIS":
        return 30
    if len(weather_df.index) > 0 and weather_df.index[0].minute != 0:
        return 0
    return 30


def resolve_dc_ac_losses(
    losses_pct: float,
    dc_losses_pct: float | None,
    ac_losses_pct: float | None,
) -> tuple[float, float]:
    """
    解析逆变器前直流损耗与逆变器后交流损耗（%）：
    - 均未传时按原有 losses_pct 守恒拆分：
      dc = min(losses_pct * 0.714, losses_pct)（14% 时约 10.0%）
      ac = (1 - (1 - losses_pct/100) / (1 - dc/100)) * 100（14% 时约 4.44%）
    - 仅传单侧时按总非限发损耗守恒反推另一侧；两者均传时直接使用。
    """
    if dc_losses_pct is not None and ac_losses_pct is not None:
        return float(dc_losses_pct), float(ac_losses_pct)

    target_factor = 1.0 - (losses_pct / 100.0)
    if dc_losses_pct is None and ac_losses_pct is None:
        dc = min(losses_pct * 0.714, losses_pct)
        dc_factor = 1.0 - (dc / 100.0)
        if dc_factor <= 0.0:
            return dc, 0.0
        ac = max(0.0, (1.0 - (target_factor / dc_factor)) * 100.0)
        return dc, ac

    if dc_losses_pct is not None:
        dc = float(dc_losses_pct)
        dc_factor = 1.0 - (dc / 100.0)
        if dc_factor <= 0.0:
            return dc, 0.0
        ac = max(0.0, min(30.0, (1.0 - (target_factor / dc_factor)) * 100.0))
        return dc, ac

    ac = float(ac_losses_pct)  # type: ignore[arg-type]
    ac_factor = 1.0 - (ac / 100.0)
    if ac_factor <= 0.0:
        return 0.0, ac
    dc = max(0.0, min(50.0, (1.0 - (target_factor / ac_factor)) * 100.0))
    return dc, ac


def run_pv_simulation(
    req: PVSimulateRequest,
    weather_df: pd.DataFrame,
    settings: ServiceSettings,
) -> PVSimulateResponse:
    """
    执行单电站 8760 小时光伏发电物理仿真（全程在 UTC 索引下计算，仅最终输出转换至 Asia/Shanghai）。

    物理流水线（P0 纠偏）：
    1. 太阳位置：采用时间区间中点时间轴 + 高程气压与气温大气折射订正；
    2. 斜面转置：perez_driesse 模型拆分直射/各向同性/环日/地平线与地面反射分量；
    3. 全分量光学 IAM：AR 减反膜玻璃 (n=1.3)，直射与环日用 physical，天空散射与地面反射用 marion_diffuse；
    4. 4 档安装方式热力学模型：open_rack / close_mount / insulated_back；
    5. 瀑布流功率结算：原始 DC -> 扣直流前损 -> PVWatts 逆变器交流限发 -> 扣交流后损 -> Asia/Shanghai 排序输出。
    """
    azimuth_deg = req.azimuth % 360.0
    offset_min = resolve_time_offset_minutes(req, weather_df)
    dc_losses_pct, ac_losses_pct = resolve_dc_ac_losses(
        req.losses_pct,
        req.dc_losses_pct,
        req.ac_losses_pct,
    )

    location = Location(
        latitude=req.lat,
        longitude=req.lon,
        tz="UTC",
        altitude=req.altitude,
    )

    # 1. 太阳位置（区间中点 + 高程气压与实时气温折射订正）
    solpos_times = weather_df.index + pd.Timedelta(minutes=offset_min)
    pressure_pa = float(pvlib.atmosphere.alt2pres(req.altitude))
    temp_for_solpos = pd.Series(weather_df["temp_air"].to_numpy(), index=solpos_times)

    solpos = location.get_solarposition(
        times=solpos_times,
        pressure=pressure_pa,
        temperature=temp_for_solpos,
    )
    solpos.index = weather_df.index

    dni_extra = pvlib.irradiance.get_extra_radiation(solpos_times)
    dni_extra.index = weather_df.index
    airmass_rel = pvlib.atmosphere.get_relative_airmass(solpos["apparent_zenith"])

    # 2. perez_driesse 连续转置模型 + 全分量 AR 镀膜玻璃 IAM (n=1.3)
    aoi_deg = pvlib.irradiance.aoi(
        req.tilt,
        azimuth_deg,
        solpos["apparent_zenith"],
        solpos["azimuth"],
    )
    sky_components = pvlib.irradiance.perez_driesse(
        surface_tilt=req.tilt,
        surface_azimuth=azimuth_deg,
        dhi=weather_df["dhi"],
        dni=weather_df["dni"],
        dni_extra=dni_extra,
        solar_zenith=solpos["apparent_zenith"],
        solar_azimuth=solpos["azimuth"],
        airmass=airmass_rel,
        return_components=True,
    )
    poa_sky_diffuse = sky_components["poa_sky_diffuse"].fillna(0.0).clip(lower=0.0)
    poa_isotropic = sky_components["poa_isotropic"].fillna(0.0).clip(lower=0.0)
    poa_circumsolar = sky_components["poa_circumsolar"].fillna(0.0).clip(lower=0.0)
    poa_horizon = sky_components["poa_horizon"].fillna(0.0).clip(lower=0.0)

    poa_ground_diffuse = pvlib.irradiance.get_ground_diffuse(
        req.tilt,
        weather_df["ghi"],
        albedo=DEFAULT_ALBEDO,
    ).fillna(0.0).clip(lower=0.0)

    poa_total = pvlib.irradiance.poa_components(
        aoi_deg,
        weather_df["dni"],
        poa_sky_diffuse,
        poa_ground_diffuse,
    )
    poa_direct = poa_total["poa_direct"].fillna(0.0).clip(lower=0.0)
    poa_global = poa_total["poa_global"].fillna(0.0).clip(lower=0.0)

    iam_direct = pvlib.iam.physical(aoi_deg, n=AR_GLASS_REFRACTIVE_INDEX).fillna(0.0).clip(lower=0.0, upper=1.0)
    iam_diffuse = pvlib.iam.marion_diffuse("physical", surface_tilt=req.tilt, n=AR_GLASS_REFRACTIVE_INDEX)
    iam_sky = float(iam_diffuse["sky"])
    iam_ground = float(iam_diffuse["ground"])

    effective_irradiance = (
        (poa_direct + poa_circumsolar) * iam_direct
        + (poa_isotropic + poa_horizon) * iam_sky
        + poa_ground_diffuse * iam_ground
    ).fillna(0.0).clip(lower=0.0)

    # 3. 4 档安装方式热力学建模 + ModelChain 直流功率仿真
    pdc0_w = req.capacity_kw * 1000.0
    eta_inv_nom = settings.default_eta_inv_nom
    pac0_w = pdc0_w / req.dc_ac_ratio
    inverter_pdc0_w = pac0_w / eta_inv_nom

    module_parameters = {
        "pdc0": pdc0_w,
        "gamma_pdc": settings.default_gamma_pdc,
    }
    inverter_parameters = {
        "pdc0": inverter_pdc0_w,
        "eta_inv_nom": eta_inv_nom,
    }
    temperature_model_parameters = TEMPERATURE_MODEL_PARAMETERS["sapm"][req.mounting_type]

    system = PVSystem(
        surface_tilt=req.tilt,
        surface_azimuth=azimuth_deg,
        module_parameters=module_parameters,
        inverter_parameters=inverter_parameters,
        temperature_model_parameters=temperature_model_parameters,
    )

    mc = ModelChain(
        system,
        location,
        dc_model="pvwatts",
        ac_model="pvwatts",
        aoi_model="no_loss",
        spectral_model="no_loss",
        losses_model="no_loss",
    )
    mc_input = pd.DataFrame(
        {
            "effective_irradiance": effective_irradiance,
            "poa_global": poa_global,
            "temp_air": weather_df["temp_air"],
            "wind_speed": weather_df["wind_speed"],
        },
        index=weather_df.index,
    )
    mc.run_model_from_effective_irradiance(mc_input)

    # 4. 直流前损 -> 逆变器限发 -> 交流后损物理瀑布流
    p_dc_raw_w = mc.results.dc.fillna(0.0).clip(lower=0.0)
    p_dc_net_w = p_dc_raw_w * (1.0 - dc_losses_pct / 100.0)
    p_ac_raw_w = pvlib.inverter.pvwatts(
        pdc=p_dc_net_w,
        pdc0=inverter_pdc0_w,
        eta_inv_nom=eta_inv_nom,
    ).fillna(0.0).clip(lower=0.0)
    net_ac_kw_utc = (p_ac_raw_w / 1000.0) * (1.0 - ac_losses_pct / 100.0)

    # 5. 最终聚合与出力序列输出前统一转换至 Asia/Shanghai 并按北京时间 01-01 ~ 12-31 排序
    net_ac_cst = net_ac_kw_utc.tz_convert("Asia/Shanghai")
    ordered_df = pd.DataFrame(
        {
            "month": net_ac_cst.index.month,
            "day": net_ac_cst.index.day,
            "hour": net_ac_cst.index.hour,
            "minute": net_ac_cst.index.minute,
            "ac_kw": net_ac_cst.to_numpy(),
        }
    ).sort_values(["month", "day", "hour", "minute"], kind="mergesort")

    annual_ac_kwh = float(ordered_df["ac_kw"].sum())
    specific_yield = annual_ac_kwh / req.capacity_kw
    capacity_factor = annual_ac_kwh / (req.capacity_kw * 8760.0)

    annual_poa_kwh_m2 = float(poa_global.sum()) / 1000.0
    performance_ratio = (specific_yield / annual_poa_kwh_m2) if annual_poa_kwh_m2 > 0.0 else 0.0

    monthly_series = ordered_df.groupby("month")["ac_kw"].sum().reindex(range(1, 13), fill_value=0.0)
    monthly_ac_kwh = [round(float(val), 2) for val in monthly_series.tolist()]
    hourly_ac_kw = [round(float(val), 4) for val in ordered_df["ac_kw"].tolist()]

    return PVSimulateResponse(
        annual_ac_kwh=round(annual_ac_kwh, 2),
        specific_yield_kwh_per_kwp=round(specific_yield, 2),
        performance_ratio=round(performance_ratio, 4),
        capacity_factor=round(capacity_factor, 4),
        monthly_ac_kwh=monthly_ac_kwh,
        hourly_ac_kw=hourly_ac_kw,
    )
