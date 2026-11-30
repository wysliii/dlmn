#!/usr/bin/env bash
# ==============================================================================
# RuoYi-LoadSim 双形态一键安全出包脚本 (Linux/macOS 版)
# 用法: ./tools/release-pack.sh --mode <source|jar> --customer <CODE> --delivery-id <DLV-ID>
# ==============================================================================
set -euo pipefail

MODE=""
CUSTOMER=""
DELIVERY_ID=""
OUT_DIR=""

while [[ $# -gt 0 ]]; do
  case "$1" in
    --mode) MODE="$2"; shift 2 ;;
    --customer) CUSTOMER="$2"; shift 2 ;;
    --delivery-id) DELIVERY_ID="$2"; shift 2 ;;
    --out-dir) OUT_DIR="$2"; shift 2 ;;
    *) echo "未知参数: $1"; exit 1 ;;
  esac
done

if [[ "$MODE" != "source" && "$MODE" != "jar" ]] || [[ -z "$CUSTOMER" ]] || [[ -z "$DELIVERY_ID" ]]; then
  echo "用法: $0 --mode <source|jar> --customer <CODE> --delivery-id <DLV-ID> [--out-dir <DIR>]"
  exit 1
fi

REPO_ROOT="$(cd "$(dirname "$0")/.." && pwd)"
OUT_DIR="${OUT_DIR:-${REPO_ROOT}/tools/release-out}"
mkdir -p "${OUT_DIR}"

STAMP="$(date +%Y%m%d_%H%M%S)"
PKG_NAME="ruoyi-loadsim-${CUSTOMER}-${MODE}-${STAMP}"
STAGE_PARENT="$(mktemp -d)"
STAGE_ROOT="${STAGE_PARENT}/${PKG_NAME}"
mkdir -p "${STAGE_ROOT}"

echo ">>> [1/5] 导出干净源码至构建沙箱: ${STAGE_ROOT}"
tar -C "${REPO_ROOT}" \
  --exclude='.git' --exclude='.idea' --exclude='backups' --exclude='tools' \
  --exclude='target' --exclude='node_modules' --exclude='dist' --exclude='dist-ssr' \
  --exclude='.npm-cache' --exclude='.venv' --exclude='.pytest_cache' --exclude='__pycache__' \
  --exclude='deploy/DEPLOY_PROD.md' --exclude='deploy/license' --exclude='deploy/license-state' \
  --exclude='deploy/mysql_data' --exclude='*.lic' --exclude='*.pem' --exclude='*.key' \
  --exclude='license.state' --exclude='license.state.tmp' --exclude='proguard_map*.txt' \
  -cf - . | tar -C "${STAGE_ROOT}" -xf -

find "${STAGE_ROOT}/ruoyi-backend/local-repo" -type f ! -name '.gitkeep' -delete 2>/dev/null || true

echo ">>> [2/5] 注入交付标识 deliveryId=${DELIVERY_ID}"
MANIFEST="${STAGE_ROOT}/loadsim-core/src/main/java/com/ruoyi/core/api/DeliveryManifest.java"
sed -i.bak "s/DELIVERY_ID = \"[^\"]*\"/DELIVERY_ID = \"${DELIVERY_ID}\"/" "${MANIFEST}"
rm -f "${MANIFEST}.bak"

if [[ "${MODE}" == "source" ]]; then
  echo ">>> [3/5] 形态 A（全源码）处理..."
  python3 -c "
import re, pathlib
p = pathlib.Path('${STAGE_ROOT}/loadsim-core/pom.xml')
p.write_text(re.sub(r'(?s)\s*<profiles>.*?</profiles>', '', p.read_text('utf-8')), 'utf-8')
c = pathlib.Path('${STAGE_ROOT}/deploy/docker-compose.yml')
c.write_text(re.sub(r'context:\s*\.\./ruoyi-backend\s*\n\s*dockerfile:\s*\.\./deploy/Dockerfile\.backend', 'context: ..\n      dockerfile: deploy/Dockerfile.backend', c.read_text('utf-8')), 'utf-8')
"
  mv -f "${STAGE_ROOT}/deploy/Dockerfile.backend.source" "${STAGE_ROOT}/deploy/Dockerfile.backend"
  echo ">>> [4/5] 验证形态 A 聚合编译..."
  (cd "${STAGE_ROOT}" && mvn clean package -DskipTests -pl ruoyi-backend -am && mvn clean)
else
  echo ">>> [3/5] 形态 B（源码 + 混淆 Jar）处理..."
  LOCAL_REPO="${STAGE_ROOT}/ruoyi-backend/local-repo"
  mvn -f "${STAGE_ROOT}/loadsim-core/pom.xml" clean deploy -Pobfuscate \
    "-DaltDeploymentRepository=loadsim-local-repo::default::file://${LOCAL_REPO}"
  if [[ -f "${STAGE_ROOT}/loadsim-core/target/proguard_map.txt" ]]; then
    cp -f "${STAGE_ROOT}/loadsim-core/target/proguard_map.txt" "${OUT_DIR}/${PKG_NAME}_proguard_map.txt"
  fi
  rm -rf "${STAGE_ROOT}/loadsim-core" "${STAGE_ROOT}/pom.xml" "${STAGE_ROOT}/deploy/Dockerfile.backend.source"
  echo ">>> [4/5] 验证形态 B 编译..."
  (cd "${STAGE_ROOT}/ruoyi-backend" && mvn clean package -DskipTests && mvn clean)
fi

echo ">>> [5/5] 压缩交付包..."
ARCHIVE="${OUT_DIR}/${PKG_NAME}.tar.gz"
tar -C "${STAGE_PARENT}" -czf "${ARCHIVE}" "${PKG_NAME}"
rm -rf "${STAGE_PARENT}"
echo ">>> 出包完成 [${MODE}]: ${ARCHIVE}"
