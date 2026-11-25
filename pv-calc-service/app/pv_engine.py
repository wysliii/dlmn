"""基于 pvlib-python 的光伏物理仿真计算引擎（P0 物理精度纠偏版）。"""

from __future__ import annotations

import numpy as np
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
SEMI_INTEGRATED_MODULE_EFFICIENCY = 0.20
SEMI_INTEGRATED_ALPHA_ABSORPTION = 0.9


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


def _repair_pvgis_hourly_start_phase(
    weather_df: pd.DataFrame,
    location: Location,
    solpos_mid: pd.DataFrame,
    solpos_times: pd.DatetimeIndex,
    dni_extra: pd.Series,
    pressure_pa: float,
    offset_min: int,
) -> tuple[pd.Series, pd.Series, pd.Series, pd.Series, bool]:
    """
    自动检测并修复 PVGIS 5.3 TMY 上游在 HH:00 整点截断与反算 DNI 造成的日出断崖及上午偏高偏差。

    判定门控（数据驱动，不影响已对齐的中点数据与 NSRDB 数据）：
    仅当 offset_min > 0 且白天 (GHI > 50 W/m²) 闭合残差显著满足
    RMSE(HH:00) < 0.5 * RMSE(HH:30) 且 RMSE(HH:30) > 5 W/m² 时触发：
    1. 恢复日出被 HH:00 低仰角清零/砍直的过渡小时 GHI（5 点积分晴空 × 次小时实测 kt）；
    2. 正常白天保留 ERA5 物理原始 DHI 并按区间中点 HH:30 重算闭合 DNI；
       仅在日出恢复小时、极低仰角 (zen > 85°) 或原 DHI 缺失时回退 Erbs 分解。
    """
    zen_mid = solpos_mid["apparent_zenith"]
    if offset_min <= 0 or len(weather_df) < 24:
        return weather_df["ghi"], weather_df["dni"], weather_df["dhi"], zen_mid, False

    solpos_start = location.get_solarposition(
        times=weather_df.index,
        pressure=pressure_pa,
        temperature=weather_df["temp_air"],
    )

    daytime_mask = weather_df["ghi"] > 50.0
    if int(daytime_mask.sum()) < 50:
        return weather_df["ghi"], weather_df["dni"], weather_df["dhi"], zen_mid, False

    cosz_start = np.cos(np.radians(solpos_start.loc[daytime_mask, "apparent_zenith"])).clip(lower=0.0)
    cosz_mid = np.cos(np.radians(zen_mid.loc[daytime_mask])).clip(lower=0.0)
    ghi_day = weather_df.loc[daytime_mask, "ghi"]
    dni_day = weather_df.loc[daytime_mask, "dni"]
    dhi_day = weather_df.loc[daytime_mask, "dhi"]

    rmse_start = float(np.sqrt(((dni_day * cosz_start + dhi_day - ghi_day) ** 2).mean()))
    rmse_mid = float(np.sqrt(((dni_day * cosz_mid + dhi_day - ghi_day) ** 2).mean()))
    if not (rmse_mid > 5.0 and rmse_start < rmse_mid * 0.5):
        return weather_df["ghi"], weather_df["dni"], weather_df["dhi"], zen_mid, False

    # 1. 仅对日出过渡候选小时及其 t+1 邻居计算 5 点积分晴空 GHI，兼顾精度与毫秒级延迟
    n_rows = len(weather_df)
    ghi_use = weather_df["ghi"].copy()
    need_restore = pd.Series(False, index=weather_df.index)
    cand_mask = (
        (solpos_mid["azimuth"] < 180.0)
        & (solpos_start["apparent_elevation"] < 3.5)
        & (solpos_mid["apparent_elevation"] > -3.5)
    ).to_numpy()
    cand_idx = np.where(cand_mask)[0]

    if cand_idx.size > 0:
        next_cand_idx = (cand_idx + 1) % n_rows
        subset_pos = np.unique(np.concatenate([cand_idx, next_cand_idx]))
        sub_times = weather_df.index[subset_pos]
        cs_sub = np.zeros(len(sub_times), dtype=float)
        for mins in (6, 18, 30, 42, 54):
            cs_q = location.get_clearsky(
                sub_times + pd.Timedelta(minutes=mins),
                model="ineichen",
            )["ghi"].to_numpy(dtype=float)
            cs_sub += cs_q / 5.0

        cs_arr = np.zeros(n_rows, dtype=float)
        cs_arr[subset_pos] = cs_sub
        cs_ghi = pd.Series(cs_arr, index=weather_df.index)

        next_ghi = pd.Series(np.roll(weather_df["ghi"].to_numpy(dtype=float), -1), index=weather_df.index)
        next_cs = pd.Series(np.roll(cs_arr, -1), index=weather_df.index)
        kt_next = pd.Series(0.0, index=weather_df.index)
        valid_next = next_cs > 30.0
        kt_next.loc[valid_next] = (
            next_ghi.loc[valid_next] / next_cs.loc[valid_next]
        ).clip(lower=0.0, upper=1.05)

        masked_sunrise = (
            (solpos_mid["azimuth"] < 180.0)
            & (solpos_start["apparent_elevation"] < 3.2)
            & (cs_ghi > 2.0)
        )
        restored = (cs_ghi * kt_next).clip(lower=0.0)
        need_restore = masked_sunrise & (
            (ghi_use <= 1.0) | (weather_df["dni"] <= 1.0) | (ghi_use < restored * 0.85)
        )
        ghi_use.loc[need_restore] = np.maximum(ghi_use.loc[need_restore], restored.loc[need_restore])

    # 2. 基于区间中点 HH:30 太阳几何恢复物理一致的 DNI / DHI：
    # 正常白天保留 ERA5 物理原始 DHI 并按 HH:30 重算闭合 DNI；仅日出恢复、极低仰角或原 DHI 缺失小时回退 Erbs
    zen_eff = zen_mid.copy()
    partial_sr = (ghi_use > 0.0) & (zen_eff > 87.5)
    zen_eff.loc[partial_sr] = 87.5

    erbs = pvlib.irradiance.erbs(ghi_use, zen_eff, solpos_times.dayofyear)
    dni_erbs = (
        pd.Series(erbs["dni"], index=weather_df.index)
        .fillna(0.0)
        .clip(lower=0.0, upper=dni_extra * 0.92)
    )
    cosz_eff = np.cos(np.radians(zen_eff)).clip(lower=0.0)
    dhi_erbs = (ghi_use - dni_erbs * cosz_eff).clip(lower=0.0)

    sunrise_low_mask = (solpos_mid["azimuth"] < 180.0) & (solpos_start["apparent_elevation"] < 3.2)
    use_erbs = (
        need_restore
        | sunrise_low_mask
        | (zen_eff > 85.0)
        | ((weather_df["dhi"] <= 0.0) & (ghi_use > 0.0))
    )
    keep_orig_dhi = (~use_erbs) & (ghi_use > 0.0) & (cosz_eff > 0.05)

    dni_use = dni_erbs.copy()
    dhi_use = dhi_erbs.copy()
    if bool(keep_orig_dhi.any()):
        dhi_orig_valid = weather_df.loc[keep_orig_dhi, "dhi"].clip(
            lower=0.0,
            upper=ghi_use.loc[keep_orig_dhi],
        )
        dni_recalc = (
            (ghi_use.loc[keep_orig_dhi] - dhi_orig_valid) / cosz_eff.loc[keep_orig_dhi]
        ).clip(lower=0.0, upper=dni_extra.loc[keep_orig_dhi] * 0.92)
        dhi_recalc = (
            ghi_use.loc[keep_orig_dhi] - dni_recalc * cosz_eff.loc[keep_orig_dhi]
        ).clip(lower=0.0)
        dni_use.loc[keep_orig_dhi] = dni_recalc
        dhi_use.loc[keep_orig_dhi] = dhi_recalc

    return ghi_use, dni_use, dhi_use, zen_eff, True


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
    4. 5 档安装方式热力学模型：SAPM 4 档 + PVsyst 半集成架空屋顶 (semi_integrated_rooftop, Uc=20)，支持自定义功率温度系数 gamma_pdc；
    5. 瀑布流功率结算：原始 DC -> 扣直流前损 -> PVWatts 逆变器交流限发与低功率启动截止 -> 扣交流后损 -> Asia/Shanghai 排序输出。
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

    ghi_use, dni_use, dhi_use, zen_eff, _repaired = _repair_pvgis_hourly_start_phase(
        weather_df=weather_df,
        location=location,
        solpos_mid=solpos,
        solpos_times=solpos_times,
        dni_extra=dni_extra,
        pressure_pa=pressure_pa,
        offset_min=offset_min,
    )
    airmass_rel = pvlib.atmosphere.get_relative_airmass(zen_eff)

    # 2. perez_driesse 连续转置模型 + 全分量 AR 镀膜玻璃 IAM (n=1.3)
    aoi_deg = pvlib.irradiance.aoi(
        req.tilt,
        azimuth_deg,
        zen_eff,
        solpos["azimuth"],
    )
    sky_components = pvlib.irradiance.perez_driesse(
        surface_tilt=req.tilt,
        surface_azimuth=azimuth_deg,
        dhi=dhi_use,
        dni=dni_use,
        dni_extra=dni_extra,
        solar_zenith=zen_eff,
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
        ghi_use,
        albedo=DEFAULT_ALBEDO,
    ).fillna(0.0).clip(lower=0.0)

    poa_total = pvlib.irradiance.poa_components(
        aoi_deg,
        dni_use,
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

    # 3. 5 档安装方式热力学建模 + ModelChain 直流功率仿真
    pdc0_w = req.capacity_kw * 1000.0
    eta_inv_nom = settings.default_eta_inv_nom
    pac0_w = pdc0_w / req.dc_ac_ratio
    inverter_pdc0_w = pac0_w / eta_inv_nom
    gamma_pdc = float(req.gamma_pdc) if req.gamma_pdc is not None else settings.default_gamma_pdc

    module_parameters: dict[str, float] = {
        "pdc0": pdc0_w,
        "gamma_pdc": gamma_pdc,
    }
    inverter_parameters = {
        "pdc0": inverter_pdc0_w,
        "eta_inv_nom": eta_inv_nom,
    }
    if req.mounting_type == "semi_integrated_rooftop":
        temperature_model = "pvsyst"
        temperature_model_parameters = TEMPERATURE_MODEL_PARAMETERS["pvsyst"]["semi_integrated"]
        module_parameters["module_efficiency"] = SEMI_INTEGRATED_MODULE_EFFICIENCY
        module_parameters["alpha_absorption"] = SEMI_INTEGRATED_ALPHA_ABSORPTION
    else:
        temperature_model = "sapm"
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
        temperature_model=temperature_model,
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

    # 4. 直流前损 -> 逆变器限发及微光启动截止 -> 交流后损物理瀑布流
    p_dc_raw_w = mc.results.dc.fillna(0.0).clip(lower=0.0)
    p_dc_net_w = p_dc_raw_w * (1.0 - dc_losses_pct / 100.0)
    p_ac_raw_w = pvlib.inverter.pvwatts(
        pdc=p_dc_net_w,
        pdc0=inverter_pdc0_w,
        eta_inv_nom=eta_inv_nom,
    ).fillna(0.0).clip(lower=0.0)
    startup_pct = (
        float(req.inverter_startup_pct)
        if req.inverter_startup_pct is not None
        else settings.default_inverter_startup_pct
    )
    if startup_pct > 0.0:
        startup_dc_w = inverter_pdc0_w * (startup_pct / 100.0)
        p_ac_raw_w = p_ac_raw_w.where(p_dc_net_w >= startup_dc_w, 0.0)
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
