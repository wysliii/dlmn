"""FastAPI pv-calc-service 无第三方依赖 RSA-3072 License 验签守卫。"""

from __future__ import annotations

import base64
import hashlib
import hmac
import json
import os
from dataclasses import dataclass
from datetime import date, datetime, timedelta, timezone
from pathlib import Path
from typing import Any

from app.license_keys import RSA_PUBLIC_KEYS

PREFIX = "LOADSIM-LIC-1"
CORE_MAJOR = 1
SHA256_DIGEST_INFO = bytes.fromhex("3031300d060960864801650304020105000420")

try:
    from zoneinfo import ZoneInfo

    TZ_SHANGHAI = ZoneInfo("Asia/Shanghai")
except Exception:  # pragma: no cover
    TZ_SHANGHAI = timezone(timedelta(hours=8))


class LicenseGuardError(Exception):
    """License 验签或授权校验失败异常。"""

    def __init__(self, code: str, message: str, status_code: int = 403) -> None:
        super().__init__(message)
        self.code = code
        self.message = message
        self.status_code = status_code


@dataclass(frozen=True)
class VerifiedLicenseInfo:
    license_id: str
    delivery_id: str
    customer: str
    kid: str
    features: frozenset[str]
    not_before: date
    expire_at: date
    grace_days: int
    core_major: int


def _b64url_decode(raw: str) -> bytes:
    padded = raw + ("=" * (-len(raw) % 4))
    return base64.urlsafe_b64decode(padded.encode("ascii"))


def _verify_rsa_pkcs1v15_sha256(signing_input: bytes, sig_bytes: bytes, n: int, e: int) -> bool:
    k = (n.bit_length() + 7) // 8
    if len(sig_bytes) != k:
        return False
    digest = hashlib.sha256(signing_input).digest()
    t = SHA256_DIGEST_INFO + digest
    ps_len = k - len(t) - 3
    if ps_len < 8:
        return False
    expected_em = b"\x00\x01" + (b"\xff" * ps_len) + b"\x00" + t
    s_int = int.from_bytes(sig_bytes, "big")
    if s_int >= n:
        return False
    m_int = pow(s_int, e, n)
    actual_em = m_int.to_bytes(k, "big")
    return hmac.compare_digest(actual_em, expected_em)


class LicenseGuard:
    """直读挂载的 license.lic 并缓存校验结果（支持按 mtime 热重载）。"""

    def __init__(self, license_path: Path) -> None:
        self.license_path = license_path
        self._cached_mtime_ns: int | None = None
        self._cached_size: int | None = None
        self._cached_info: VerifiedLicenseInfo | None = None

    @staticmethod
    def resolve_default_path() -> Path:
        raw = os.getenv("LOADSIM_LICENSE_PATH", "").strip()
        if raw:
            return Path(raw).resolve()
        return Path("/etc/loadsim/license.lic")

    def verify_startup(self) -> VerifiedLicenseInfo:
        info = self._load_and_verify()
        self._check_dates(info)
        return info

    def verify_request(self, required_feature: str = "pvestimate") -> VerifiedLicenseInfo:
        info = self._load_and_verify()
        self._check_dates(info)
        if required_feature and required_feature.lower() not in info.features:
            raise LicenseGuardError(
                "L005",
                f"[授权受限 L005] 当前授权未包含「{required_feature}」模块权限",
                status_code=403,
            )
        return info

    def _load_and_verify(self) -> VerifiedLicenseInfo:
        path = self.license_path
        if not path.is_file():
            raise LicenseGuardError("L001", f"[授权受限 L001] 未找到授权文件: {path}", status_code=403)
        try:
            st = path.stat()
            if (
                self._cached_info is not None
                and self._cached_mtime_ns == st.st_mtime_ns
                and self._cached_size == st.st_size
            ):
                return self._cached_info
            raw_text = path.read_text(encoding="utf-8").strip()
        except OSError as exc:
            raise LicenseGuardError("L001", f"[授权受限 L001] 读取授权文件失败: {exc}", status_code=403) from exc

        parts = raw_text.split(".")
        if len(parts) != 4 or parts[0] != PREFIX:
            raise LicenseGuardError("L002", "[授权受限 L002] 授权文件格式非法", status_code=403)

        kid = parts[1]
        payload_b64 = parts[2]
        sig_b64 = parts[3]

        key_entry = RSA_PUBLIC_KEYS.get(kid)
        if key_entry is None:
            raise LicenseGuardError("L002", f"[授权受限 L002] 不支持的授权密钥版本 kid={kid}", status_code=403)

        signing_input = f"{parts[0]}.{kid}.{payload_b64}".encode("utf-8")
        try:
            sig_bytes = _b64url_decode(sig_b64)
            sig_ok = _verify_rsa_pkcs1v15_sha256(
                signing_input,
                sig_bytes,
                int(key_entry["n"]),
                int(key_entry["e"]),
            )
        except Exception as exc:
            raise LicenseGuardError("L002", f"[授权受限 L002] 授权签名验证失败: {exc}", status_code=403) from exc

        if not sig_ok:
            raise LicenseGuardError("L002", "[授权受限 L002] 授权数字签名校验未通过，文件可能被篡改", status_code=403)

        try:
            payload_obj: dict[str, Any] = json.loads(_b64url_decode(payload_b64).decode("utf-8"))
        except Exception as exc:
            raise LicenseGuardError("L002", "[授权受限 L002] 授权载荷解析失败", status_code=403) from exc

        if (
            int(payload_obj.get("v", -1)) != 1
            or str(payload_obj.get("kid", "")) != kid
            or int(payload_obj.get("coreMajor", -1)) != CORE_MAJOR
        ):
            raise LicenseGuardError("L002", "[授权受限 L002] 授权版本、kid 或主版本不匹配", status_code=403)

        try:
            not_before = date.fromisoformat(str(payload_obj["notBefore"]))
            expire_at = date.fromisoformat(str(payload_obj["expireAt"]))
        except Exception as exc:
            raise LicenseGuardError("L002", "[授权受限 L002] 授权日期字段非法", status_code=403) from exc

        features_raw = payload_obj.get("features") or []
        features = frozenset(str(x).strip().lower() for x in features_raw if str(x).strip())

        info = VerifiedLicenseInfo(
            license_id=str(payload_obj.get("licenseId", "")),
            delivery_id=str(payload_obj.get("deliveryId", "")),
            customer=str(payload_obj.get("customer", "")),
            kid=kid,
            features=features,
            not_before=not_before,
            expire_at=expire_at,
            grace_days=max(0, int(payload_obj.get("graceDays", 0))),
            core_major=int(payload_obj.get("coreMajor", -1)),
        )
        self._cached_mtime_ns = st.st_mtime_ns
        self._cached_size = st.st_size
        self._cached_info = info
        return info

    @staticmethod
    def _check_dates(info: VerifiedLicenseInfo) -> None:
        today = datetime.now(TZ_SHANGHAI).date()
        if today < info.not_before:
            raise LicenseGuardError(
                "L003",
                f"[授权受限 L003] 授权尚未生效，生效日期: {info.not_before.isoformat()}",
                status_code=403,
            )
        grace_end = info.expire_at + timedelta(days=info.grace_days)
        if today > grace_end:
            raise LicenseGuardError(
                "L003",
                f"[授权受限 L003] 软件授权已过期（到期日 {info.expire_at.isoformat()}，宽限 {info.grace_days} 天），请联系厂商续期",
                status_code=403,
            )
