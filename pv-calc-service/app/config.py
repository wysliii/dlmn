"""无状态光伏计算微服务配置（从环境变量读取，不依赖外部数据库）。"""

from __future__ import annotations

import os
from dataclasses import dataclass
from pathlib import Path


@dataclass(frozen=True)
class ServiceSettings:
    """运行期不可变服务配置。"""

    weather_base_dir: Path | None = None
    weather_cache_max_entries: int = 64
    default_gamma_pdc: float = -0.0035
    default_eta_inv_nom: float = 0.96
    default_inverter_startup_pct: float = 1.0
    log_level: str = "INFO"
    license_path: Path | None = None


def _parse_int_env(name: str, default: int, *, minimum: int = 0) -> int:
    raw = os.getenv(name, "").strip()
    if not raw:
        return default
    try:
        value = int(raw)
    except ValueError as exc:
        raise ValueError(f"环境变量 {name} 必须为整数，实际: {raw!r}") from exc
    if value < minimum:
        raise ValueError(f"环境变量 {name} 不能小于 {minimum}，实际: {value}")
    return value


def _parse_float_env(name: str, default: float) -> float:
    raw = os.getenv(name, "").strip()
    if not raw:
        return default
    try:
        return float(raw)
    except ValueError as exc:
        raise ValueError(f"环境变量 {name} 必须为浮点数，实际: {raw!r}") from exc


def load_settings_from_env() -> ServiceSettings:
    """从环境变量加载 ServiceSettings。"""
    base_dir_raw = os.getenv("PV_WEATHER_BASE_DIR", "").strip()
    weather_base_dir = Path(base_dir_raw).resolve() if base_dir_raw else None

    cache_max = _parse_int_env("PV_WEATHER_CACHE_SIZE", 64, minimum=0)
    gamma_pdc = _parse_float_env("PV_DEFAULT_GAMMA_PDC", -0.0035)
    eta_inv_nom = _parse_float_env("PV_DEFAULT_ETA_INV_NOM", 0.96)
    if not (0.5 <= eta_inv_nom <= 1.0):
        raise ValueError(f"PV_DEFAULT_ETA_INV_NOM 应在 [0.5, 1.0] 范围内，实际: {eta_inv_nom}")

    inverter_startup_pct = _parse_float_env("PV_DEFAULT_INVERTER_STARTUP_PCT", 1.0)
    if not (0.0 <= inverter_startup_pct <= 5.0):
        raise ValueError(
            f"PV_DEFAULT_INVERTER_STARTUP_PCT 应在 [0.0, 5.0] 范围内，实际: {inverter_startup_pct}"
        )

    log_level = os.getenv("LOG_LEVEL", "INFO").strip().upper() or "INFO"
    lic_raw = os.getenv("LOADSIM_LICENSE_PATH", "").strip()
    license_path = Path(lic_raw).resolve() if lic_raw else Path("/etc/loadsim/license.lic")
    return ServiceSettings(
        weather_base_dir=weather_base_dir,
        weather_cache_max_entries=cache_max,
        default_gamma_pdc=gamma_pdc,
        default_eta_inv_nom=eta_inv_nom,
        default_inverter_startup_pct=inverter_startup_pct,
        log_level=log_level,
        license_path=license_path,
    )
