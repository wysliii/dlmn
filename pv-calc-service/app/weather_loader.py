"""本地/共享挂载卷标准 8760 小时气象 CSV 加载器（含路径安全校验与 mtime 感知 LRU 缓存）。"""

from __future__ import annotations

import threading
from collections import OrderedDict
from pathlib import Path

import numpy as np
import pandas as pd

REQUIRED_COLUMNS = ("timestamp", "ghi", "dni", "dhi", "temp_air", "wind_speed")
NUMERIC_COLUMNS = ("ghi", "dni", "dhi", "temp_air", "wind_speed")
HOURS_PER_YEAR = 8760
TARGET_TIMEZONE = "Asia/Shanghai"


class WeatherPathNotAllowedError(PermissionError):
    """请求的气象路径不在允许的基础目录内或非合法 CSV 文件。"""


class WeatherFileNotFoundError(FileNotFoundError):
    """气象 CSV 文件不存在。"""


class InvalidWeatherFileError(ValueError):
    """气象 CSV 列格式、8760 长度、UTC+8 时区或数值合法性不满足要求。"""


class WeatherLoader:
    """线程安全、文件修改感知的有界 LRU 气象数据加载器。"""

    def __init__(self, base_dir: Path | None = None, max_cache_entries: int = 64) -> None:
        self._base_dir = base_dir.resolve() if base_dir is not None else None
        self._max_cache_entries = max(0, int(max_cache_entries))
        self._cache: OrderedDict[tuple[str, int, int], pd.DataFrame] = OrderedDict()
        self._lock = threading.Lock()

    @property
    def cache_size(self) -> int:
        with self._lock:
            return len(self._cache)

    def clear_cache(self) -> None:
        with self._lock:
            self._cache.clear()

    def resolve_path(self, weather_file_path: str) -> Path:
        raw_path = Path(weather_file_path)
        if raw_path.suffix.lower() != ".csv":
            raise WeatherPathNotAllowedError(f"气象文件必须为 .csv 后缀: {weather_file_path}")

        try:
            resolved = raw_path.resolve()
        except OSError as exc:
            raise WeatherPathNotAllowedError(f"无法解析气象文件路径: {weather_file_path}") from exc

        if self._base_dir is not None and not resolved.is_relative_to(self._base_dir):
            raise WeatherPathNotAllowedError(
                f"气象文件路径越权访问基础目录 {self._base_dir}: {resolved}"
            )

        if not resolved.is_file():
            raise WeatherFileNotFoundError(f"气象文件不存在: {resolved}")

        return resolved

    def load(self, weather_file_path: str) -> pd.DataFrame:
        resolved = self.resolve_path(weather_file_path)
        try:
            stat = resolved.stat()
        except OSError as exc:
            raise WeatherFileNotFoundError(f"无法读取气象文件属性: {resolved}") from exc

        cache_key = (str(resolved), int(stat.st_mtime_ns), int(stat.st_size))
        if self._max_cache_entries > 0:
            with self._lock:
                cached = self._cache.get(cache_key)
                if cached is not None:
                    self._cache.move_to_end(cache_key)
                    return cached.copy()

        df = self._read_and_validate_csv(resolved)

        if self._max_cache_entries > 0:
            with self._lock:
                self._cache[cache_key] = df
                self._cache.move_to_end(cache_key)
                while len(self._cache) > self._max_cache_entries:
                    self._cache.popitem(last=False)

        return df.copy()

    @staticmethod
    def _read_and_validate_csv(csv_path: Path) -> pd.DataFrame:
        try:
            raw_df = pd.read_csv(csv_path, encoding="utf-8-sig")
        except Exception as exc:
            raise InvalidWeatherFileError(f"读取气象 CSV 失败 ({csv_path.name}): {exc}") from exc

        raw_df.columns = [str(col).strip() for col in raw_df.columns]
        missing_cols = [col for col in REQUIRED_COLUMNS if col not in raw_df.columns]
        if missing_cols:
            raise InvalidWeatherFileError(f"气象 CSV 缺少必需列 {missing_cols}，实际表头: {list(raw_df.columns)}")

        if len(raw_df) != HOURS_PER_YEAR:
            raise InvalidWeatherFileError(f"气象 CSV 行数必须严格为 {HOURS_PER_YEAR}，实际: {len(raw_df)}")

        try:
            ts_series = pd.to_datetime(raw_df["timestamp"], format="ISO8601", errors="raise")
        except Exception as exc:
            raise InvalidWeatherFileError(f"timestamp 列必须为合法 ISO-8601 格式: {exc}") from exc

        if ts_series.dt.tz is None:
            raise InvalidWeatherFileError("timestamp 列必须包含时区信息（例如 +08:00）")

        ts_cst = ts_series.dt.tz_convert(TARGET_TIMEZONE)
        if ts_cst.isna().any():
            raise InvalidWeatherFileError("timestamp 列存在缺失或无法解析的时间戳")

        if not ts_cst.is_monotonic_increasing or not ts_cst.is_unique:
            raise InvalidWeatherFileError("timestamp 列必须按 UTC+8 严格递增且无重复")

        if ((ts_cst.dt.month == 2) & (ts_cst.dt.day == 29)).any():
            raise InvalidWeatherFileError("标准 8760 气象文件不允许包含闰年 2 月 29 日")

        cleaned = pd.DataFrame(index=pd.DatetimeIndex(ts_cst, name="timestamp"))
        for col in NUMERIC_COLUMNS:
            try:
                series = pd.to_numeric(raw_df[col], errors="raise").astype("float64")
            except Exception as exc:
                raise InvalidWeatherFileError(f"列 {col} 包含非数值数据: {exc}") from exc

            values = series.to_numpy()
            if not np.all(np.isfinite(values)):
                raise InvalidWeatherFileError(f"列 {col} 包含 NaN 或 Inf")

            if col in ("ghi", "dni", "dhi", "wind_speed"):
                min_val = float(np.min(values))
                if min_val < -0.01:
                    raise InvalidWeatherFileError(f"列 {col} 存在异常负值: {min_val}")
                series = series.clip(lower=0.0)

            cleaned[col] = series.to_numpy()

        return cleaned
