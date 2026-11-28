#!/usr/bin/env bash
# Builds a release APK whose compiled-in default API address is this machine's
# LAN IP (or an address you pass in). Phones that never opened server settings
# will talk to that host.
#
# Examples:
#   ./build-apk.sh
#   ./build-apk.sh --port 8080
#   ./build-apk.sh --host 192.168.1.10
#   ./build-apk.sh --api-base-url http://192.168.1.10:8080

set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$ROOT"

SERVER_HOST=""
PORT=8080
SCHEME=http
API_BASE_URL=""

usage() {
  cat <<'EOF'
用法: ./build-apk.sh [选项]

选项:
  --host HOST            默认 API 主机（局域网 IP 或域名）
  --port PORT            默认 API 端口（默认 8080）
  --scheme http|https    默认协议（默认 http）
  --api-base-url URL     直接指定完整默认 API 地址
  -h, --help             显示帮助

示例:
  ./build-apk.sh
  ./build-apk.sh --host 192.168.1.10
  ./build-apk.sh --port 8080
  ./build-apk.sh --api-base-url http://192.168.1.10:8080
EOF
}

while [[ $# -gt 0 ]]; do
  case "$1" in
    --host)
      SERVER_HOST="${2:?--host 需要参数}"
      shift 2
      ;;
    --port)
      PORT="${2:?--port 需要参数}"
      shift 2
      ;;
    --scheme)
      SCHEME="${2:?--scheme 需要参数}"
      shift 2
      ;;
    --api-base-url)
      API_BASE_URL="${2:?--api-base-url 需要参数}"
      shift 2
      ;;
    -h|--help)
      usage
      exit 0
      ;;
    *)
      echo "未知参数: $1" >&2
      usage >&2
      exit 1
      ;;
  esac
done

get_lan_ipv4() {
  local ip=""

  # Prefer a global-scope address on ethernet / wifi, skip docker / bridges / VPN.
  if command -v ip >/dev/null 2>&1; then
    ip="$(
      ip -4 -o addr show scope global 2>/dev/null \
        | awk '{print $2,$4}' \
        | grep -vE 'docker|br-|veth|virbr|tun|tailscale|wg|vmnet|vbox' \
        | awk '
            $1 ~ /^(en|eth|wl|wlan)/ { print 0, $2; next }
            { print 1, $2 }
          ' \
        | sort -n \
        | awk 'NR==1 { print $2 }' \
        | cut -d/ -f1
    )"
  fi

  if [[ -z "$ip" ]] && command -v hostname >/dev/null 2>&1; then
    ip="$(
      hostname -I 2>/dev/null \
        | tr ' ' '\n' \
        | grep -E '^[0-9]+\.[0-9]+\.[0-9]+\.[0-9]+$' \
        | grep -vE '^127\.|^169\.254\.|^172\.(1[7-9]|2[0-9]|3[0-1])\.' \
        | head -1
    )"
  fi

  printf '%s' "$ip"
}

if [[ -z "$API_BASE_URL" ]]; then
  if [[ -z "$SERVER_HOST" ]]; then
    SERVER_HOST="$(get_lan_ipv4)"
    if [[ -z "$SERVER_HOST" ]]; then
      echo "没有找到可用的本机局域网 IP，请用 --host 或 --api-base-url 指定。" >&2
      exit 1
    fi
  fi
  if [[ "$SCHEME" != "http" && "$SCHEME" != "https" ]]; then
    echo "Scheme 只能是 http 或 https。" >&2
    exit 1
  fi
  if ! [[ "$PORT" =~ ^[0-9]+$ ]] || (( PORT < 1 || PORT > 65535 )); then
    echo "端口要在 1 到 65535 之间。" >&2
    exit 1
  fi
  API_BASE_URL="${SCHEME}://${SERVER_HOST}:${PORT}"
fi

if ! command -v flutter >/dev/null 2>&1; then
  echo "未找到 flutter，请先安装并把 Flutter SDK 加入 PATH。" >&2
  exit 1
fi

# Read Android SDK path from local.properties when env vars are empty.
if [[ -z "${ANDROID_HOME:-}${ANDROID_SDK_ROOT:-}" && -f "$ROOT/android/local.properties" ]]; then
  sdk_dir="$(
    grep -E '^sdk\.dir=' "$ROOT/android/local.properties" \
      | head -1 \
      | cut -d= -f2- \
      | sed 's/\\:/:/g; s/\\\\/\//g'
  )"
  if [[ -n "$sdk_dir" ]]; then
    export ANDROID_HOME="$sdk_dir"
    export ANDROID_SDK_ROOT="$sdk_dir"
  fi
fi

# Cursor sandbox may redirect GRADLE_USER_HOME into a cold cache.
if [[ "${GRADLE_USER_HOME:-}" == *cursor-sandbox-cache* ]]; then
  unset GRADLE_USER_HOME
fi

# Global ~/.gradle/init.gradle that rewrites project repositories conflicts with
# Flutter's includeBuild (FAIL_ON_PROJECT_REPOS). Use an isolated home that
# reuses the normal caches/wrapper without loading that init script.
if [[ -f "${HOME}/.gradle/init.gradle" ]]; then
  isolated_home="$ROOT/.gradle-build-home"
  mkdir -p "$isolated_home"
  ln -sfn "${HOME}/.gradle/caches" "$isolated_home/caches"
  ln -sfn "${HOME}/.gradle/wrapper" "$isolated_home/wrapper"
  if [[ -d "${HOME}/.gradle/native" ]]; then
    ln -sfn "${HOME}/.gradle/native" "$isolated_home/native"
  fi
  export GRADLE_USER_HOME="$isolated_home"
fi

echo "默认 API 地址: $API_BASE_URL"
flutter pub get
flutter build apk --release --dart-define="WHAA_API_BASE_URL=$API_BASE_URL"

apk="$ROOT/build/app/outputs/flutter-apk/app-release.apk"
echo "APK: $apk"
echo "未改过服务器设置的安装包会默认请求 $API_BASE_URL"
