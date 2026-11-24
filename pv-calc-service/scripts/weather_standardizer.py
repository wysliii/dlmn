"""
中国区典型气象年（TMY）数据解析、原生 UTC 标准化、去闰日与 8760 小时质检模块。

核心约束（P0 精度纠偏后）：
1. 仅使用 Python 标准库，无第三方编译依赖，兼容 Python 3.11+。
2. 停止 UTC+8 环形平移与半点线性插值：保留原生 UTC 时间轴（剔除 2 月 29 日），
   太阳位置与区间中点对齐交由计算引擎通过 irradiance_time_offset_minutes 精确处理。
3. 导出标准 UTF-8 CSV，严格包含 6 列：
   timestamp (ISO-8601 UTC), ghi, dni, dhi, temp_air, wind_speed
"""

from __future__ import annotations

import calendar
import csv
import hashlib
import io
import math
import os
from dataclasses import dataclass
from datetime import datetime, timedelta, timezone
from pathlib import Path
from typing import Any, Iterable, Sequence

UTC_TZ = timezone.utc
UTC_PLUS_8 = timezone(timedelta(hours=8))
HOURS_PER_NON_LEAP_YEAR = 8760
MINUTES_PER_NON_LEAP_YEAR = HOURS_PER_NON_LEAP_YEAR * 60  # 525600
STANDARD_CSV_HEADER = ("timestamp", "ghi", "dni", "dhi", "temp_air", "wind_speed")


class WeatherDataQualityError(ValueError):
    """气象原始数据缺失、越界、格式异常或太阳对齐自检失败时抛出。"""


@dataclass(frozen=True)
class RawWeatherPoint:
    """解析后的单条气象原始采样记录。"""

    month: int
    day: int
    hour: int
    minute: int
    ghi: float
    dni: float
    dhi: float
    temp_air: float
    wind_speed: float
    source_tz_offset_hours: float = 0.0


@dataclass(frozen=True)
class StandardWeatherRow:
    """标准化后的原生 UTC 单小时气象记录。"""

    timestamp: str
    ghi: float
    dni: float
    dhi: float
    temp_air: float
    wind_speed: float


@dataclass(frozen=True)
class StandardizedWeatherResult:
    """标准化输出结果及质检摘要指标。"""

    rows: tuple[StandardWeatherRow, ...]
    altitude_m: float
    source_lat: float | None
    source_lon: float | None
    interpolated_hours: int
    dropped_leap_hours: int
    half_hour_aligned: bool = False
    irradiance_time_offset_minutes: int = 0


def _to_finite_float(raw: Any, field_name: str) -> float:
    try:
        val = float(raw)
    except (TypeError, ValueError) as exc:
        raise WeatherDataQualityError(f"字段 {field_name} 非法数值: {raw!r}") from exc
    if not math.isfinite(val):
        raise WeatherDataQualityError(f"字段 {field_name} 包含 NaN/Inf: {raw!r}")
    return val


def _to_optional_float(raw: Any, default: float = 0.0) -> float:
    try:
        val = float(raw)
        return val if math.isfinite(val) else default
    except (TypeError, ValueError):
        return default


def _lookup_col_index(headers: Sequence[str], candidates: Sequence[str], label: str) -> int:
    normalized_map = {h.strip().lower(): idx for idx, h in enumerate(headers)}
    for name in candidates:
        idx = normalized_map.get(name.strip().lower())
        if idx is not None:
            return idx
    raise WeatherDataQualityError(f"NSRDB CSV 缺少必要列 {label} (候选列名: {list(candidates)}, 实际表头: {list(headers)})")


def parse_nsrdb_himawari_csv(csv_text: str) -> tuple[list[RawWeatherPoint], dict[str, Any]]:
    """
    解析 NSRDB Himawari TMY CSV 文本。

    NSRDB Himawari 默认记录为整点瞬时或已按自身分钟标签对齐，
    irradiance_time_offset_minutes 默认记为 0 分钟。
    """
    if not csv_text or not csv_text.strip():
        raise WeatherDataQualityError("NSRDB 响应内容为空")

    reader = csv.reader(io.StringIO(csv_text.lstrip("\ufeff")))
    meta_dict: dict[str, str] = {}
    meta_keys: list[str] | None = None
    data_headers: list[str] | None = None
    data_rows: list[list[str]] = []

    for row in reader:
        if not row or not any(cell.strip() for cell in row):
            continue
        stripped = [cell.strip() for cell in row]
        lower_set = {c.lower() for c in stripped}

        if data_headers is None and {"year", "month", "day", "hour"}.issubset(lower_set):
            data_headers = stripped
            continue

        if data_headers is None:
            if meta_keys is None:
                meta_keys = stripped
            elif not meta_dict and len(stripped) >= 2:
                for k, v in zip(meta_keys, stripped):
                    if k:
                        meta_dict[k.strip().lower()] = v.strip()
            continue

        data_rows.append(stripped)

    if data_headers is None or not data_rows:
        raise WeatherDataQualityError("NSRDB CSV 未找到有效数据表头或数据行")

    idx_month = _lookup_col_index(data_headers, ("Month", "month"), "Month")
    idx_day = _lookup_col_index(data_headers, ("Day", "day"), "Day")
    idx_hour = _lookup_col_index(data_headers, ("Hour", "hour"), "Hour")
    idx_minute = None
    for cand in ("Minute", "minute"):
        if cand.lower() in {h.lower() for h in data_headers}:
            idx_minute = _lookup_col_index(data_headers, ("Minute", "minute"), "Minute")
            break

    idx_ghi = _lookup_col_index(data_headers, ("GHI", "ghi"), "GHI")
    idx_dni = _lookup_col_index(data_headers, ("DNI", "dni"), "DNI")
    idx_dhi = _lookup_col_index(data_headers, ("DHI", "dhi"), "DHI")
    idx_temp = _lookup_col_index(
        data_headers,
        ("Temperature", "Dry Bulb Temperature", "air_temperature", "Tdry", "temp_air"),
        "Temperature",
    )
    idx_wind = _lookup_col_index(data_headers, ("Wind Speed", "wind_speed", "Wspd"), "Wind Speed")

    tz_offset = _to_optional_float(
        meta_dict.get("time zone") or meta_dict.get("timezone") or meta_dict.get("local time zone"),
        default=0.0,
    )
    elevation = _to_optional_float(meta_dict.get("elevation") or meta_dict.get("altitude"), default=0.0)
    src_lat = _to_optional_float(meta_dict.get("latitude"), default=math.nan)
    src_lon = _to_optional_float(meta_dict.get("longitude"), default=math.nan)

    max_needed_idx = max(
        idx_month,
        idx_day,
        idx_hour,
        idx_minute if idx_minute is not None else 0,
        idx_ghi,
        idx_dni,
        idx_dhi,
        idx_temp,
        idx_wind,
    )

    points: list[RawWeatherPoint] = []
    for line_no, row in enumerate(data_rows, start=1):
        if len(row) <= max_needed_idx:
            raise WeatherDataQualityError(f"NSRDB CSV 第 {line_no} 数据行列数不足: {len(row)} <= {max_needed_idx}")
        try:
            month = int(float(row[idx_month]))
            day = int(float(row[idx_day]))
            hour = int(float(row[idx_hour]))
            minute = int(float(row[idx_minute])) if idx_minute is not None else 0
        except ValueError as exc:
            raise WeatherDataQualityError(f"NSRDB CSV 第 {line_no} 行日期列格式错误: {row[:5]}") from exc

        points.append(
            RawWeatherPoint(
                month=month,
                day=day,
                hour=hour,
                minute=minute,
                ghi=_to_finite_float(row[idx_ghi], "GHI"),
                dni=_to_finite_float(row[idx_dni], "DNI"),
                dhi=_to_finite_float(row[idx_dhi], "DHI"),
                temp_air=_to_finite_float(row[idx_temp], "Temperature"),
                wind_speed=_to_finite_float(row[idx_wind], "Wind Speed"),
                source_tz_offset_hours=tz_offset,
            )
        )

    meta = {
        "altitude_m": elevation,
        "source_lat": None if math.isnan(src_lat) else src_lat,
        "source_lon": None if math.isnan(src_lon) else src_lon,
        "source_tz_offset_hours": tz_offset,
        "irradiance_time_offset_minutes": 0,
    }
    return points, meta


def parse_pvgis_tmy_json(payload: dict[str, Any]) -> tuple[list[RawWeatherPoint], dict[str, Any]]:
    """
    解析 PVGIS 5.3 TMY JSON 响应体。

    PVGIS ERA5 整点标签实为该小时区间均值/积分，有效太阳位置对应 HH:30 区间中点，
    irradiance_time_offset_minutes 默认记为 +30 分钟。
    """
    if not isinstance(payload, dict):
        raise WeatherDataQualityError("PVGIS 响应不是合法 JSON 对象")

    if "message" in payload and "outputs" not in payload:
        raise WeatherDataQualityError(f"PVGIS 返回错误消息: {payload.get('message')}")

    outputs = payload.get("outputs") or {}
    hourly = outputs.get("tmy_hourly")
    if not isinstance(hourly, list) or not hourly:
        raise WeatherDataQualityError("PVGIS JSON 缺少 outputs.tmy_hourly 或数据为空")

    location = (payload.get("inputs") or {}).get("location") or {}
    elevation = _to_optional_float(location.get("elevation"), default=0.0)
    src_lat = _to_optional_float(location.get("latitude"), default=math.nan)
    src_lon = _to_optional_float(location.get("longitude"), default=math.nan)

    points: list[RawWeatherPoint] = []
    for idx, rec in enumerate(hourly):
        if not isinstance(rec, dict):
            raise WeatherDataQualityError(f"PVGIS 第 {idx} 条记录不是对象")
        time_str = rec.get("time(UTC)") or rec.get("time")
        if not isinstance(time_str, str) or not time_str.strip():
            raise WeatherDataQualityError(f"PVGIS 第 {idx} 条记录缺少 time(UTC) 字段")

        ts_clean = time_str.strip()
        try:
            dt = datetime.strptime(ts_clean, "%Y%m%d:%H%M")
        except ValueError:
            try:
                dt = datetime.fromisoformat(ts_clean.replace("Z", "+00:00"))
            except ValueError as exc:
                raise WeatherDataQualityError(f"PVGIS 时间格式无法解析: {time_str!r}") from exc

        points.append(
            RawWeatherPoint(
                month=dt.month,
                day=dt.day,
                hour=dt.hour,
                minute=dt.minute,
                ghi=_to_finite_float(rec.get("G(h)"), "G(h)"),
                dni=_to_finite_float(rec.get("Gb(n)"), "Gb(n)"),
                dhi=_to_finite_float(rec.get("Gd(h)"), "Gd(h)"),
                temp_air=_to_finite_float(rec.get("T2m"), "T2m"),
                wind_speed=_to_finite_float(rec.get("WS10m"), "WS10m"),
                source_tz_offset_hours=0.0,
            )
        )

    meta = {
        "altitude_m": elevation,
        "source_lat": None if math.isnan(src_lat) else src_lat,
        "source_lon": None if math.isnan(src_lon) else src_lon,
        "source_tz_offset_hours": 0.0,
        "irradiance_time_offset_minutes": 30,
    }
    return points, meta


def _sanitize_values(ghi: float, dni: float, dhi: float, temp_air: float, wind_speed: float) -> tuple[float, float, float, float, float]:
    """物理合理性校验与微小负辐照/风速钳位。"""
    def clamp_non_negative(val: float, name: str, max_val: float) -> float:
        if val < -5.0:
            raise WeatherDataQualityError(f"字段 {name} 出现严重负值: {val}")
        if val < 0.0:
            val = 0.0
        if val > max_val:
            raise WeatherDataQualityError(f"字段 {name} 超出物理上限 {max_val}: {val}")
        return val

    ghi_c = clamp_non_negative(ghi, "ghi", 1600.0)
    dni_c = clamp_non_negative(dni, "dni", 1600.0)
    dhi_c = clamp_non_negative(dhi, "dhi", 1600.0)
    wind_c = clamp_non_negative(wind_speed, "wind_speed", 80.0)

    if temp_air < -65.0 or temp_air > 65.0:
        raise WeatherDataQualityError(f"气温 temp_air 超出合理范围 [-65, 65] °C: {temp_air}")

    return ghi_c, dni_c, dhi_c, temp_air, wind_c


def _interpolate_missing_ring(slots: list[tuple[float, float, float, float, float] | None]) -> tuple[list[tuple[float, float, float, float, float]], int]:
    """在 8760 小时环形序列上对少数缺失槽位做线性插值补齐。"""
    n = len(slots)
    missing_indices = [i for i, item in enumerate(slots) if item is None]
    if not missing_indices:
        return [item for item in slots if item is not None], 0

    filled: list[tuple[float, float, float, float, float] | None] = list(slots)
    for idx in missing_indices:
        prev_dist = 1
        while prev_dist < n and slots[(idx - prev_dist) % n] is None:
            prev_dist += 1
        next_dist = 1
        while next_dist < n and slots[(idx + next_dist) % n] is None:
            next_dist += 1
        prev_val = slots[(idx - prev_dist) % n]
        next_val = slots[(idx + next_dist) % n]
        if prev_val is None or next_val is None:
            raise WeatherDataQualityError("无法在全空序列上执行缺时插值")

        weight = prev_dist / float(prev_dist + next_dist)
        filled[idx] = tuple(
            prev_val[k] * (1.0 - weight) + next_val[k] * weight
            for k in range(5)
        )  # type: ignore[assignment]

    return [item for item in filled if item is not None], len(missing_indices)


def standardize_to_utc_8760(
    raw_points: Iterable[RawWeatherPoint],
    *,
    ref_year: int = 2026,
    lon_wgs84: float | None = None,
    altitude_m: float = 0.0,
    source_lat: float | None = None,
    source_lon: float | None = None,
    max_missing_hours: int = 24,
    verify_solar_alignment: bool = True,
    irradiance_time_offset_minutes: int = 0,
) -> StandardizedWeatherResult:
    """
    将原始 TMY 气象记录标准化为原生 UTC 8760 小时 CSV：
    - 参考非闰年 ref_year（默认 2026 年，共 365 天 = 8760 小时）
    - 严格剔除 2 月 29 日
    - 保留原生 UTC 时间轴（不做 UTC+8 环形平移，不做半点线性插值）
    - 仅在 Asia/Shanghai 视图下结合经度做白天/深夜物理自检（无 06:00-20:00 硬截断）
    """
    if calendar.isleap(ref_year):
        raise ValueError(f"参考年份 ref_year={ref_year} 必须为非闰年以保证严格 8760 小时")

    year_start_utc = datetime(ref_year, 1, 1, 0, 0, tzinfo=UTC_TZ)
    dropped_leap_hours = 0

    minute_buckets: dict[int, list[tuple[float, float, float, float, float]]] = {}
    observed_minutes: set[int] = set()

    for pt in raw_points:
        if pt.month == 2 and pt.day == 29:
            dropped_leap_hours += 1
            continue

        if not (1 <= pt.month <= 12):
            raise WeatherDataQualityError(f"非法月份: {pt.month}")
        if not (0 <= pt.hour <= 23) or not (0 <= pt.minute <= 59):
            raise WeatherDataQualityError(f"非法时分: {pt.hour:02d}:{pt.minute:02d}")

        try:
            point_dt = datetime(ref_year, pt.month, pt.day, pt.hour, pt.minute, tzinfo=UTC_TZ)
        except ValueError as exc:
            raise WeatherDataQualityError(f"非法非闰年日期: {pt.month:02d}-{pt.day:02d}") from exc

        base_minutes = int(round((point_dt - year_start_utc).total_seconds() / 60.0))
        if abs(pt.source_tz_offset_hours) > 1e-6:
            shift_to_utc = int(round(-pt.source_tz_offset_hours * 60.0))
            utc_minutes = (base_minutes + shift_to_utc) % MINUTES_PER_NON_LEAP_YEAR
        else:
            utc_minutes = base_minutes

        observed_minutes.add(utc_minutes % 60)
        sanitized = _sanitize_values(pt.ghi, pt.dni, pt.dhi, pt.temp_air, pt.wind_speed)
        minute_buckets.setdefault(utc_minutes, []).append(sanitized)

    if not minute_buckets:
        raise WeatherDataQualityError("剔除闰日后未剩余任何有效气象记录")

    if len(observed_minutes) > 1:
        raise WeatherDataQualityError(f"检测到混合分钟偏移 {sorted(observed_minutes)}，无法确定统一采样相位")

    minute_offset = next(iter(observed_minutes))

    slots: list[tuple[float, float, float, float, float] | None] = [None] * HOURS_PER_NON_LEAP_YEAR
    for utc_min, vals in minute_buckets.items():
        hour_idx = (utc_min // 60) % HOURS_PER_NON_LEAP_YEAR
        count = float(len(vals))
        avg_tuple = tuple(sum(v[k] for v in vals) / count for k in range(5))
        slots[hour_idx] = avg_tuple  # type: ignore[assignment]

    missing_count = sum(1 for s in slots if s is None)
    if missing_count > max_missing_hours:
        raise WeatherDataQualityError(
            f"有效小时数不足：8760 小时中缺失 {missing_count} 小时（允许上限 {max_missing_hours}）"
        )

    dense_slots, interpolated_hours = _interpolate_missing_ring(slots)
    if len(dense_slots) != HOURS_PER_NON_LEAP_YEAR:
        raise WeatherDataQualityError(f"标准化结果长度异常: {len(dense_slots)} != {HOURS_PER_NON_LEAP_YEAR}")

    total_ghi = sum(item[0] for item in dense_slots)
    if total_ghi <= 0.0:
        raise WeatherDataQualityError("全年 GHI 总和 <= 0，气象数据无效")

    # 在 Asia/Shanghai 只读视图下结合地方经度做太阳对齐自检（不改动原生 UTC 时间轴，无固定 06:00-20:00 截断）
    if verify_solar_alignment and (lon_wgs84 is None or 70.0 <= lon_wgs84 <= 140.0):
        lon_ref = float(lon_wgs84) if lon_wgs84 is not None else 120.0
        lon_shift_hours = (lon_ref - 120.0) / 15.0
        noon_ghi: list[float] = []
        midnight_ghi: list[float] = []

        for hour_idx in range(HOURS_PER_NON_LEAP_YEAR):
            dt_utc = year_start_utc + timedelta(hours=hour_idx, minutes=minute_offset)
            dt_cst_mid = (dt_utc + timedelta(minutes=irradiance_time_offset_minutes)).astimezone(UTC_PLUS_8)
            local_solar_hour = (dt_cst_mid.hour + dt_cst_mid.minute / 60.0 + lon_shift_hours) % 24.0
            ghi_val = dense_slots[hour_idx][0]

            if 10.0 <= local_solar_hour <= 14.0:
                noon_ghi.append(ghi_val)
            elif local_solar_hour >= 23.0 or local_solar_hour <= 1.0:
                midnight_ghi.append(ghi_val)

        avg_noon = sum(noon_ghi) / len(noon_ghi)
        avg_midnight = sum(midnight_ghi) / len(midnight_ghi)
        if avg_noon <= max(20.0, avg_midnight * 5.0) or avg_midnight > 5.0:
            raise WeatherDataQualityError(
                f"Asia/Shanghai 视图太阳对齐物理自检失败 (lon={lon_ref:.2f}°E): "
                f"地方正午平均GHI={avg_noon:.2f} W/m², 地方深夜平均GHI={avg_midnight:.2f} W/m²（可能时区偏移错误）"
            )

    rows: list[StandardWeatherRow] = []
    for hour_idx, (ghi, dni, dhi, temp_air, wind_speed) in enumerate(dense_slots):
        ts = (year_start_utc + timedelta(hours=hour_idx, minutes=minute_offset)).isoformat(timespec="seconds")
        rows.append(
            StandardWeatherRow(
                timestamp=ts,
                ghi=round(ghi, 3),
                dni=round(dni, 3),
                dhi=round(dhi, 3),
                temp_air=round(temp_air, 3),
                wind_speed=round(wind_speed, 3),
            )
        )

    return StandardizedWeatherResult(
        rows=tuple(rows),
        altitude_m=round(altitude_m, 2),
        source_lat=source_lat,
        source_lon=source_lon,
        interpolated_hours=interpolated_hours,
        dropped_leap_hours=dropped_leap_hours,
        half_hour_aligned=False,
        irradiance_time_offset_minutes=int(irradiance_time_offset_minutes),
    )


def standardize_to_utc8_8760(
    raw_points: Iterable[RawWeatherPoint],
    *,
    ref_year: int = 2026,
    lon_wgs84: float | None = None,
    altitude_m: float = 0.0,
    source_lat: float | None = None,
    source_lon: float | None = None,
    max_missing_hours: int = 24,
    verify_solar_alignment: bool = True,
    irradiance_time_offset_minutes: int = 0,
) -> StandardizedWeatherResult:
    """向后兼容别名：P0 改造后已统一保留原生 UTC 时间轴（委托 standardize_to_utc_8760）。"""
    return standardize_to_utc_8760(
        raw_points,
        ref_year=ref_year,
        lon_wgs84=lon_wgs84,
        altitude_m=altitude_m,
        source_lat=source_lat,
        source_lon=source_lon,
        max_missing_hours=max_missing_hours,
        verify_solar_alignment=verify_solar_alignment,
        irradiance_time_offset_minutes=irradiance_time_offset_minutes,
    )


def write_standard_csv_atomic(rows: Sequence[StandardWeatherRow], output_path: Path) -> str:
    """
    原子写出严格 6 列 UTF-8 标准气象 CSV，并返回 SHA-256 校验和。
    """
    if len(rows) != HOURS_PER_NON_LEAP_YEAR:
        raise WeatherDataQualityError(f"拒绝写入非 8760 行数据: 实际 {len(rows)} 行")

    output_path.parent.mkdir(parents=True, exist_ok=True)
    tmp_path = output_path.parent / f".{output_path.name}.tmp.{os.getpid()}"

    hasher = hashlib.sha256()
    buf = io.StringIO()
    writer = csv.writer(buf, lineterminator="\n")
    writer.writerow(STANDARD_CSV_HEADER)
    for r in rows:
        writer.writerow((
            r.timestamp,
            f"{r.ghi:.3f}",
            f"{r.dni:.3f}",
            f"{r.dhi:.3f}",
            f"{r.temp_air:.3f}",
            f"{r.wind_speed:.3f}",
        ))

    payload_bytes = buf.getvalue().encode("utf-8")
    hasher.update(payload_bytes)
    checksum = hasher.hexdigest()

    try:
        with open(tmp_path, "wb") as fh:
            fh.write(payload_bytes)
        os.replace(tmp_path, output_path)
    finally:
        if tmp_path.exists():
            try:
                tmp_path.unlink()
            except OSError:
                pass

    return checksum


def validate_existing_standard_csv(csv_path: Path) -> tuple[bool, str | None]:
    """
    断点续传复用检查：确认已有本地 CSV 为合法 6 列 8760 行带时区文件（兼容原生 UTC 与历史 +08:00）并计算 SHA-256。
    """
    if not csv_path.is_file() or csv_path.stat().st_size == 0:
        return False, None

    try:
        raw_bytes = csv_path.read_bytes()
        text = raw_bytes.decode("utf-8")
    except (OSError, UnicodeDecodeError):
        return False, None

    reader = csv.reader(io.StringIO(text))
    try:
        header = next(reader)
    except StopIteration:
        return False, None

    if tuple(h.strip() for h in header) != STANDARD_CSV_HEADER:
        return False, None

    row_count = 0
    prev_dt: datetime | None = None
    for row in reader:
        if len(row) != 6:
            return False, None
        ts = row[0].strip()
        try:
            dt = datetime.fromisoformat(ts.replace("Z", "+00:00"))
        except ValueError:
            return False, None
        if dt.tzinfo is None:
            return False, None
        if dt.month == 2 and dt.day == 29:
            return False, None
        if prev_dt is not None and dt <= prev_dt:
            return False, None
        prev_dt = dt

        for num_str in row[1:]:
            try:
                val = float(num_str)
            except ValueError:
                return False, None
            if not math.isfinite(val):
                return False, None
        row_count += 1

    if row_count != HOURS_PER_NON_LEAP_YEAR:
        return False, None

    return True, hashlib.sha256(raw_bytes).hexdigest()
