#!/usr/bin/env bash
# ==============================================================================
# 若依 (RuoYi-Vue3) 电力负荷汇聚与 8760 小时时序模拟系统 Linux 原生部署脚本
# 适用系统: CentOS 7+/8+, Rocky Linux, Ubuntu 20.04+, openEuler, 麒麟 Kylin
# 用法: chmod +x deploy-linux.sh && ./deploy-linux.sh {build|start|stop|restart|status|systemd}
# ==============================================================================

set -e

APP_NAME="ruoyi-loadsim-backend"
PROJECT_ROOT="$(cd "$(dirname "$0")/.." && pwd)"
BACKEND_DIR="${PROJECT_ROOT}/ruoyi-backend"
FRONTEND_DIR="${PROJECT_ROOT}/ruoyi-frontend"
JAR_PATH="${BACKEND_DIR}/target/${APP_NAME}.jar"
PID_FILE="/var/run/${APP_NAME}.pid"
LOG_FILE="${PROJECT_ROOT}/deploy/backend.log"

# 商业授权文件路径配置（默认证书 /etc/loadsim/license.lic，可写状态 /var/lib/loadsim/license.state）
# 若需支持管理员在线热续期，应确保后端运行进程对 LOADSIM_LICENSE_PATH 及其所在目录拥有写权限（用于写入临时文件与备份并原子替换）
export LOADSIM_LICENSE_PATH="${LOADSIM_LICENSE_PATH:-/etc/loadsim/license.lic}"
export LOADSIM_LICENSE_STATE_PATH="${LOADSIM_LICENSE_STATE_PATH:-/var/lib/loadsim/license.state}"

# MySQL 环境变量配置 (可根据生产实际环境修改)
export SPRING_PROFILES_ACTIVE="${SPRING_PROFILES_ACTIVE:-mysql}"
export MYSQL_HOST="${MYSQL_HOST:-127.0.0.1}"
export MYSQL_PORT="${MYSQL_PORT:-3306}"
export MYSQL_DB="${MYSQL_DB:-ry_loadsim}"
export MYSQL_USER="${MYSQL_USER:-root}"
export MYSQL_PASS="${MYSQL_PASS:-root}"
export JAVA_OPTS="-Xms512m -Xmx1024m -XX:+UseG1GC -XX:+UseStringDeduplication -Dfile.encoding=UTF-8"

build_all() {
    echo ">>> [1/2] 正在编译打包 Spring Boot 后端 (${BACKEND_DIR})..."
    if [ -f "${PROJECT_ROOT}/pom.xml" ] && [ -d "${PROJECT_ROOT}/loadsim-core" ]; then
        echo ">>> 检测到形态 A（全源码聚合工程），从项目根目录执行聚合编译..."
        cd "${PROJECT_ROOT}"
        mvn clean package -DskipTests -pl ruoyi-backend -am
    else
        echo ">>> 检测到形态 B（离线 local-repo 模式），从 ruoyi-backend 目录执行离线编译..."
        cd "${BACKEND_DIR}"
        mvn clean package -DskipTests
    fi
    echo ">>> 后端 Jar 包生成完毕: ${JAR_PATH}"

    echo ">>> [2/2] 正在编译打包 Vue3 前端 (${FRONTEND_DIR})..."
    cd "${FRONTEND_DIR}"
    npm install --registry=https://registry.npmmirror.com
    npm run build
    echo ">>> 前端静态资源生成完毕: ${FRONTEND_DIR}/dist"
}

start_app() {
    if [ -f "${PID_FILE}" ] && kill -0 "$(cat "${PID_FILE}")" 2>/dev/null; then
        echo ">>> ${APP_NAME} 已在运行中 (PID: $(cat "${PID_FILE}"))"
        return 0
    fi
    if [ ! -f "${JAR_PATH}" ]; then
        echo ">>> 未找到 ${JAR_PATH}，先执行构建..."
        build_all
    fi
    mkdir -p "$(dirname "${LOADSIM_LICENSE_STATE_PATH}")"
    echo ">>> 正在启动 ${APP_NAME} (Profile=${SPRING_PROFILES_ACTIVE}, License=${LOADSIM_LICENSE_PATH})..."
    nohup java ${JAVA_OPTS} -jar "${JAR_PATH}" > "${LOG_FILE}" 2>&1 &
    echo $! > "${PID_FILE}"
    sleep 2
    echo ">>> 启动成功! PID=$(cat "${PID_FILE}"), 日志路径: ${LOG_FILE}"
}

stop_app() {
    if [ -f "${PID_FILE}" ]; then
        PID="$(cat "${PID_FILE}")"
        if kill -0 "${PID}" 2>/dev/null; then
            echo ">>> 正在停止 ${APP_NAME} (PID=${PID})..."
            kill "${PID}"
            sleep 3
            kill -9 "${PID}" 2>/dev/null || true
        fi
        rm -f "${PID_FILE}"
        echo ">>> ${APP_NAME} 已停止。"
    else
        echo ">>> ${APP_NAME} 未运行。"
    fi
}

status_app() {
    if [ -f "${PID_FILE}" ] && kill -0 "$(cat "${PID_FILE}")" 2>/dev/null; then
        echo ">>> ${APP_NAME} 运行正常 (PID: $(cat "${PID_FILE}"))"
    else
        echo ">>> ${APP_NAME} 未运行"
    fi
}

install_systemd() {
    mkdir -p /etc/loadsim /var/lib/loadsim
    cat >/etc/systemd/system/ruoyi-loadsim.service <<EOF
[Unit]
Description=RuoYi LoadSim 8760 Hour Power Load Simulation Service
After=network.target mysqld.service

[Service]
Type=simple
WorkingDirectory=${BACKEND_DIR}
Environment="SPRING_PROFILES_ACTIVE=${SPRING_PROFILES_ACTIVE}"
Environment="MYSQL_HOST=${MYSQL_HOST}"
Environment="MYSQL_PORT=${MYSQL_PORT}"
Environment="MYSQL_DB=${MYSQL_DB}"
Environment="MYSQL_USER=${MYSQL_USER}"
Environment="MYSQL_PASS=${MYSQL_PASS}"
Environment="LOADSIM_LICENSE_PATH=${LOADSIM_LICENSE_PATH}"
Environment="LOADSIM_LICENSE_STATE_PATH=${LOADSIM_LICENSE_STATE_PATH}"
ExecStart=/usr/bin/java ${JAVA_OPTS} -jar ${JAR_PATH}
Restart=on-failure
RestartSec=10
RestartPreventExitStatus=78

[Install]
WantedBy=multi-user.target
EOF
    systemctl daemon-reload
    systemctl enable ruoyi-loadsim.service
    echo ">>> 已成功注册 systemd 服务 (含退出码 78 防死循环保护): systemctl start ruoyi-loadsim"
}

case "${1:-}" in
    build)   build_all ;;
    start)   start_app ;;
    stop)    stop_app ;;
    restart) stop_app && start_app ;;
    status)  status_app ;;
    systemd) install_systemd ;;
    *)
        echo "用法: $0 {build|start|stop|restart|status|systemd}"
        exit 1
        ;;
esac
