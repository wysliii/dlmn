"""FastAPI 无状态光伏物理仿真微服务入口。"""

from __future__ import annotations

import logging
import sys
import time

import pvlib
from fastapi import FastAPI, Request
from fastapi.responses import JSONResponse

from app import __version__
from app.config import ServiceSettings, load_settings_from_env
from app.license_guard import LicenseGuard, LicenseGuardError
from app.pv_engine import run_pv_simulation
from app.schemas import ErrorResponse, HealthResponse, PVSimulateRequest, PVSimulateResponse
from app.weather_loader import (
    InvalidWeatherFileError,
    WeatherFileNotFoundError,
    WeatherLoader,
    WeatherPathNotAllowedError,
)

LOGGER = logging.getLogger("pv_calc_service")


def create_app(settings: ServiceSettings | None = None) -> FastAPI:
    """构建配置独立的 FastAPI 应用实例，便于生产启动与测试隔离。"""
    active_settings = settings if settings is not None else load_settings_from_env()
    logging.basicConfig(
        level=getattr(logging, active_settings.log_level, logging.INFO),
        format="%(asctime)s [%(levelname)s] %(name)s - %(message)s",
    )

    loader = WeatherLoader(
        base_dir=active_settings.weather_base_dir,
        max_cache_entries=active_settings.weather_cache_max_entries,
    )
    resolved_lic_path = (
        active_settings.license_path
        if active_settings.license_path is not None
        else LicenseGuard.resolve_default_path()
    )
    license_guard = LicenseGuard(resolved_lic_path)
    lic_info = license_guard.verify_startup()
    LOGGER.info(
        "pv-calc-service License 校验通过: customer=%s, licenseId=%s, expireAt=%s, features=%s",
        lic_info.customer,
        lic_info.license_id,
        lic_info.expire_at.isoformat(),
        sorted(lic_info.features),
    )

    application = FastAPI(
        title="PV Generation Simulation Service",
        version=__version__,
        description="基于 pvlib-python 的无状态 8760 小时光伏发电物理仿真微服务",
    )
    application.state.settings = active_settings
    application.state.weather_loader = loader
    application.state.license_guard = license_guard

    @application.exception_handler(LicenseGuardError)
    async def handle_license_error(_request: Request, exc: LicenseGuardError) -> JSONResponse:
        return JSONResponse(
            status_code=exc.status_code,
            content=ErrorResponse(code=f"LICENSE_{exc.code}", message=exc.message).model_dump(),
        )

    @application.exception_handler(WeatherPathNotAllowedError)
    async def handle_path_not_allowed(_request: Request, exc: WeatherPathNotAllowedError) -> JSONResponse:
        return JSONResponse(
            status_code=403,
            content=ErrorResponse(code="WEATHER_PATH_NOT_ALLOWED", message=str(exc)).model_dump(),
        )

    @application.exception_handler(WeatherFileNotFoundError)
    async def handle_file_not_found(_request: Request, exc: WeatherFileNotFoundError) -> JSONResponse:
        return JSONResponse(
            status_code=404,
            content=ErrorResponse(code="WEATHER_FILE_NOT_FOUND", message=str(exc)).model_dump(),
        )

    @application.exception_handler(InvalidWeatherFileError)
    async def handle_invalid_weather_file(_request: Request, exc: InvalidWeatherFileError) -> JSONResponse:
        return JSONResponse(
            status_code=422,
            content=ErrorResponse(code="INVALID_WEATHER_FILE", message=str(exc)).model_dump(),
        )

    @application.exception_handler(Exception)
    async def handle_unexpected_error(_request: Request, exc: Exception) -> JSONResponse:
        LOGGER.exception("光伏仿真计算发生未预期异常: %s", exc)
        return JSONResponse(
            status_code=500,
            content=ErrorResponse(
                code="SIMULATION_INTERNAL_ERROR",
                message="光伏物理仿真计算失败，请检查服务端日志",
            ).model_dump(),
        )

    @application.get("/health", response_model=HealthResponse, tags=["Health"])
    @application.get("/api/v1/pv/health", response_model=HealthResponse, tags=["Health"])
    def health_check() -> HealthResponse:
        return HealthResponse(
            status="ok",
            service="pv-calc-service",
            pvlib_version=pvlib.__version__,
            cache_entries=loader.cache_size,
        )

    @application.post("/api/v1/pv/simulate", response_model=PVSimulateResponse, tags=["Simulation"])
    def simulate_pv(req: PVSimulateRequest) -> PVSimulateResponse:
        license_guard.verify_request("pvestimate")
        t0 = time.perf_counter()
        weather_df = loader.load(req.weather_file_path)
        result = run_pv_simulation(req, weather_df, active_settings)
        elapsed_ms = (time.perf_counter() - t0) * 1000.0
        LOGGER.info(
            "PV仿真完成: lat=%.4f, lon=%.4f, cap=%.2fkWp, tilt=%.1f°, azimuth=%.1f°, "
            "annual=%.2fkWh, PR=%.4f, cost=%.1fms",
            req.lat,
            req.lon,
            req.capacity_kw,
            req.tilt,
            req.azimuth,
            result.annual_ac_kwh,
            result.performance_ratio,
            elapsed_ms,
        )
        return result

    return application


try:
    app = create_app()
except LicenseGuardError as exc:
    if "pytest" in sys.modules:
        app = None  # type: ignore[assignment]
    else:
        print(f"=========================================================================", file=sys.stderr)
        print(f"  [pv-calc-service 授权启动拦截] 错误码: {exc.code}", file=sys.stderr)
        print(f"  原因: {exc.message}", file=sys.stderr)
        print(f"=========================================================================", file=sys.stderr)
        sys.exit(78)
