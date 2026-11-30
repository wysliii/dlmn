"""pv-calc-service RSA-3072 LicenseGuard 单元测试（含跨语言 Java license-tool 互操作验证）。"""

from __future__ import annotations

import base64
import json
import os
import subprocess
import sys
from datetime import date, timedelta
from pathlib import Path

import pytest
from fastapi.testclient import TestClient

SERVICE_ROOT = Path(__file__).resolve().parents[1]
REPO_ROOT = SERVICE_ROOT.parent
if str(SERVICE_ROOT) not in sys.path:
    sys.path.insert(0, str(SERVICE_ROOT))

from app.config import ServiceSettings  # noqa: E402
from app.license_guard import LicenseGuard, LicenseGuardError  # noqa: E402
from app.main import create_app  # noqa: E402


def _find_tool_and_key() -> tuple[Path, Path]:
    tool_jar = REPO_ROOT / "tools" / "license-tool" / "target" / "license-tool.jar"
    priv_key = REPO_ROOT / "tools" / "license-tool" / "keys" / "K2026A_private.pem"
    if not tool_jar.is_file() or not priv_key.is_file():
        pytest.skip("仅厂商研发环境包含 license-tool.jar 与测试私钥")
    return tool_jar, priv_key


def _issue_license(
    out_path: Path,
    *,
    features: str = "loadsim,pvstorage,rooftop,pvestimate",
    expire: str | None = None,
    grace: int = 15,
) -> Path:
    tool_jar, priv_key = _find_tool_and_key()
    if expire is None:
        expire = (date.today() + timedelta(days=30)).isoformat()
    cmd = [
        "java",
        "-Dfile.encoding=UTF-8",
        "-jar",
        str(tool_jar),
        "issue",
        "--kid",
        "K2026A",
        "--customer",
        "PyTest测试客户",
        "--customer-code",
        "PY-TEST",
        "--delivery-id",
        "DLV-PYTEST",
        "--features",
        features,
        "--expire",
        expire,
        "--grace",
        str(grace),
        "--bind",
        "NONE",
        "--core-major",
        "1",
        "--key",
        str(priv_key),
        "--out",
        str(out_path),
    ]
    subprocess.run(cmd, check=True, capture_output=True, text=True, encoding="utf-8")
    return out_path


def test_python_verifies_java_issued_license(tmp_path: Path) -> None:
    lic_path = _issue_license(tmp_path / "valid.lic")
    guard = LicenseGuard(lic_path)
    info = guard.verify_request("pvestimate")
    assert info.kid == "K2026A"
    assert "pvestimate" in info.features


def test_tampered_license_rejected_l002(tmp_path: Path) -> None:
    lic_path = _issue_license(tmp_path / "tamper.lic")
    raw = lic_path.read_text(encoding="utf-8").strip()
    parts = raw.split(".")
    payload_bytes = base64.urlsafe_b64decode(parts[2] + "=" * (-len(parts[2]) % 4))
    obj = json.loads(payload_bytes.decode("utf-8"))
    obj["customer"] = "Evil Tampered"
    new_payload = base64.urlsafe_b64encode(json.dumps(obj).encode("utf-8")).decode("ascii").rstrip("=")
    tampered_path = tmp_path / "tampered_out.lic"
    tampered_path.write_text(f"{parts[0]}.{parts[1]}.{new_payload}.{parts[3]}\n", encoding="utf-8")

    with pytest.raises(LicenseGuardError) as exc_info:
        LicenseGuard(tampered_path).verify_startup()
    assert exc_info.value.code == "L002"


def test_expired_beyond_grace_rejected_l003(tmp_path: Path) -> None:
    expired_day = (date.today() - timedelta(days=30)).isoformat()
    lic_path = _issue_license(tmp_path / "expired.lic", expire=expired_day, grace=5)
    with pytest.raises(LicenseGuardError) as exc_info:
        LicenseGuard(lic_path).verify_startup()
    assert exc_info.value.code == "L003"


def test_missing_pvestimate_feature_returns_403_on_simulate(tmp_path: Path) -> None:
    lic_path = _issue_license(tmp_path / "no_pvestimate.lic", features="loadsim,pvstorage")
    settings = ServiceSettings(weather_base_dir=tmp_path, license_path=lic_path)
    client = TestClient(create_app(settings))

    # /health 正常
    health = client.get("/health")
    assert health.status_code == 200

    # /api/v1/pv/simulate 被拦截 403
    resp = client.post(
        "/api/v1/pv/simulate",
        json={
            "lat": 31.23,
            "lon": 121.47,
            "altitude": 10.0,
            "capacity_kw": 100.0,
            "tilt": 25.0,
            "azimuth": 180.0,
            "losses_pct": 14.0,
            "dc_ac_ratio": 1.15,
            "weather_file_path": str(tmp_path / "missing.csv"),
        },
    )
    assert resp.status_code == 403
    body = resp.json()
    assert body["code"] == "LICENSE_L005"
