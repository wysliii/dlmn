"""FastAPI 请求与响应 Pydantic v2 契约定义。"""

from __future__ import annotations

from pydantic import BaseModel, Field, field_validator


class PVSimulateRequest(BaseModel):
    """POST /api/v1/pv/simulate 请求参数。"""

    lat: float = Field(..., ge=-90.0, le=90.0, allow_inf_nan=False, description="WGS-84 纬度")
    lon: float = Field(..., ge=-180.0, le=180.0, allow_inf_nan=False, description="WGS-84 经度")
    altitude: float = Field(default=0.0, ge=-500.0, le=9000.0, allow_inf_nan=False, description="海拔高度 (m)")
    capacity_kw: float = Field(..., gt=0.0, le=10_000_000.0, allow_inf_nan=False, description="直流装机容量 (kWp)")
    tilt: float = Field(..., ge=0.0, le=90.0, allow_inf_nan=False, description="组件倾角 (°)")
    azimuth: float = Field(
        default=180.0,
        ge=0.0,
        le=360.0,
        allow_inf_nan=False,
        description="罗盘方位角 (°): 0=正北, 90=正东, 180=正南, 270=正西",
    )
    losses_pct: float = Field(default=14.0, ge=0.0, lt=100.0, allow_inf_nan=False, description="系统综合损耗 (%)")
    dc_ac_ratio: float = Field(default=1.15, ge=0.5, le=3.0, allow_inf_nan=False, description="容配比 (DC/AC)")
    weather_file_path: str = Field(..., min_length=1, max_length=1024, description="标准 8760 小时气象 CSV 文件路径")

    @field_validator("weather_file_path")
    @classmethod
    def validate_weather_file_path(cls, value: str) -> str:
        cleaned = value.strip()
        if not cleaned:
            raise ValueError("weather_file_path 不能为空白字符串")
        if "\x00" in cleaned:
            raise ValueError("weather_file_path 包含非法空字节")
        return cleaned


class PVSimulateResponse(BaseModel):
    """POST /api/v1/pv/simulate 响应体。"""

    annual_ac_kwh: float = Field(..., description="年总发电量 (kWh)")
    specific_yield_kwh_per_kwp: float = Field(..., description="单位装机年发电量 / 等效满发小时数 (kWh/kWp)")
    performance_ratio: float = Field(..., description="系统性能比 PR")
    capacity_factor: float = Field(..., description="容量因子 CF")
    monthly_ac_kwh: list[float] = Field(..., min_length=12, max_length=12, description="1~12 月发电量数组 (kWh)")
    hourly_ac_kw: list[float] = Field(..., min_length=8760, max_length=8760, description="8760 小时逐时交流功率 (kW)")


class HealthResponse(BaseModel):
    """健康检查响应体。"""

    status: str
    service: str
    pvlib_version: str
    cache_entries: int


class ErrorResponse(BaseModel):
    """统一错误响应体。"""

    code: str
    message: str
