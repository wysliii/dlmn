"""基于 pvlib-python 的光伏物理仿真计算引擎。"""

from __future__ import annotations

import pandas as pd
from pvlib.location import Location
from pvlib.modelchain import ModelChain
from pvlib.pvsystem import PVSystem
from pvlib.temperature import TEMPERATURE_MODEL_PARAMETERS

from app.config import ServiceSettings
from app.schemas import PVSimulateRequest, PVSimulateResponse


def run_pv_simulation(
    req: PVSimulateRequest,
    weather_df: pd.DataFrame,
    settings: ServiceSettings,
) -> PVSimulateResponse:
    """
    执行单电站 8760 小时光伏发电物理仿真。

    建模约束：
    - 坐标：WGS-84，时区统一 Asia/Shanghai (UTC+8)
    - 方位角：罗盘角标准 (0=正北, 90=正东, 180=正南, 270=正西)
    - 模型链：dc_model="pvwatts", ac_model="pvwatts", aoi_model="physical",
             spectral_model="no_loss", losses_model="no_loss"
    - 系统损耗：统一在交流侧按 (1 - losses_pct / 100) 扣除一次，避免与默认损耗重复叠加
    """
    location = Location(
        latitude=req.lat,
        longitude=req.lon,
        tz="Asia/Shanghai",
        altitude=req.altitude,
    )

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
    temperature_model_parameters = TEMPERATURE_MODEL_PARAMETERS["sapm"]["open_rack_glass_polymer"]

    system = PVSystem(
        surface_tilt=req.tilt,
        surface_azimuth=req.azimuth % 360.0,
        module_parameters=module_parameters,
        inverter_parameters=inverter_parameters,
        temperature_model_parameters=temperature_model_parameters,
    )

    mc = ModelChain(
        system,
        location,
        dc_model="pvwatts",
        ac_model="pvwatts",
        aoi_model="physical",
        spectral_model="no_loss",
        losses_model="no_loss",
    )
    mc.run_model(weather_df)

    ac_raw_w = mc.results.ac.fillna(0.0).clip(lower=0.0)
    loss_factor = 1.0 - (req.losses_pct / 100.0)
    net_ac_kw = (ac_raw_w / 1000.0) * loss_factor

    annual_ac_kwh = float(net_ac_kw.sum())
    specific_yield = annual_ac_kwh / req.capacity_kw
    capacity_factor = annual_ac_kwh / (req.capacity_kw * 8760.0)

    poa_global = mc.results.total_irrad["poa_global"].fillna(0.0).clip(lower=0.0)
    annual_poa_kwh_m2 = float(poa_global.sum()) / 1000.0
    performance_ratio = (specific_yield / annual_poa_kwh_m2) if annual_poa_kwh_m2 > 0.0 else 0.0

    monthly_series = net_ac_kw.groupby(net_ac_kw.index.month).sum().reindex(range(1, 13), fill_value=0.0)
    monthly_ac_kwh = [round(float(val), 2) for val in monthly_series.tolist()]
    hourly_ac_kw = [round(float(val), 4) for val in net_ac_kw.tolist()]

    return PVSimulateResponse(
        annual_ac_kwh=round(annual_ac_kwh, 2),
        specific_yield_kwh_per_kwp=round(specific_yield, 2),
        performance_ratio=round(performance_ratio, 4),
        capacity_factor=round(capacity_factor, 4),
        monthly_ac_kwh=monthly_ac_kwh,
        hourly_ac_kw=hourly_ac_kw,
    )
