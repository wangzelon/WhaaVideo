#!/usr/bin/env bash
# Ubuntu 上一键安装 NVIDIA 驱动 + NVIDIA Container Toolkit，供 Docker NVENC 转码使用。
# 需要：sudo；有 NVIDIA 显卡；装完驱动后通常要重启一次。
set -euo pipefail

log() { printf '%s\n' "$*"; }
die() { printf 'ERROR: %s\n' "$*" >&2; exit 1; }

need_cmd() {
  command -v "$1" >/dev/null 2>&1 || die "缺少命令：$1"
}

if [[ "${EUID}" -ne 0 ]]; then
  die "请用 root 或 sudo 运行：sudo bash scripts/install-nvidia-ubuntu.sh"
fi

need_cmd apt-get
need_cmd curl

if [[ ! -f /etc/os-release ]]; then
  die "无法识别系统（缺少 /etc/os-release）"
fi
# shellcheck source=/dev/null
. /etc/os-release
[[ "${ID}" == "ubuntu" ]] || die "仅支持 Ubuntu，当前是：${ID}"
CODENAME="${VERSION_CODENAME:-}"
[[ -n "${CODENAME}" ]] || die "无法读取 Ubuntu 代号（VERSION_CODENAME）"

export DEBIAN_FRONTEND=noninteractive

log "==> 检测 NVIDIA GPU"
if ! lspci 2>/dev/null | grep -qi 'nvidia'; then
  if ! command -v nvidia-smi >/dev/null 2>&1; then
    log "警告：lspci 未看到 NVIDIA 设备。若确认有卡，可继续；否则装完也无法加速。"
  fi
fi

log "==> 安装 NVIDIA 专有驱动（ubuntu-drivers 推荐版本）"
apt-get -o Acquire::Retries=5 update
apt-get -o Acquire::Retries=5 install --no-install-recommends -y \
  ubuntu-drivers-common \
  ca-certificates \
  curl \
  gnupg

if command -v nvidia-smi >/dev/null 2>&1 && nvidia-smi >/dev/null 2>&1; then
  log "已有可用的 nvidia-smi，跳过驱动安装。"
  nvidia-smi || true
else
  ubuntu-drivers install || die "ubuntu-drivers install 失败。可手动：ubuntu-drivers devices && apt install nvidia-driver-XXX"
  NEED_REBOOT=1
fi

log "==> 安装 NVIDIA Container Toolkit"
if ! command -v nvidia-ctk >/dev/null 2>&1; then
  curl -fsSL https://nvidia.github.io/libnvidia-container/gpgkey \
    | gpg --dearmor -o /usr/share/keyrings/nvidia-container-toolkit-keyring.gpg
  curl -fsSL "https://nvidia.github.io/libnvidia-container/stable/deb/nvidia-container-toolkit.list" \
    | sed 's#deb https://#deb [signed-by=/usr/share/keyrings/nvidia-container-toolkit-keyring.gpg] https://#g' \
    > /etc/apt/sources.list.d/nvidia-container-toolkit.list
  apt-get -o Acquire::Retries=5 update
  apt-get -o Acquire::Retries=5 install --no-install-recommends -y nvidia-container-toolkit
else
  log "已检测到 nvidia-ctk，跳过 Toolkit 安装。"
fi

if command -v docker >/dev/null 2>&1; then
  log "==> 配置 Docker 使用 NVIDIA runtime"
  nvidia-ctk runtime configure --runtime=docker
  if command -v systemctl >/dev/null 2>&1; then
    systemctl restart docker || log "警告：重启 docker 失败，请手动 systemctl restart docker"
  else
    log "警告：无 systemctl，请手动重启 Docker 守护进程"
  fi
else
  log "警告：未检测到 docker。装好 Docker 后请执行：nvidia-ctk runtime configure --runtime=docker && systemctl restart docker"
fi

log "==> 冒烟检查"
if command -v nvidia-smi >/dev/null 2>&1; then
  if nvidia-smi; then
    log "nvidia-smi：OK"
  else
    log "nvidia-smi 失败——多半需要重启后再试。"
    NEED_REBOOT=1
  fi
else
  log "尚未出现 nvidia-smi——装完驱动后请重启，再执行 nvidia-smi。"
  NEED_REBOOT=1
fi

if command -v docker >/dev/null 2>&1 && command -v nvidia-smi >/dev/null 2>&1; then
  if docker run --rm --gpus all nvidia/cuda:12.6.0-base-ubuntu22.04 nvidia-smi >/dev/null 2>&1; then
    log "Docker GPU 透传：OK"
  else
    log "警告：docker --gpus all 冒烟未通过。重启后再试，或检查 nvidia-container-toolkit。"
  fi
fi

log ""
log "完成。"
log "启用本仓库 GPU 转码："
log "  docker compose -f docker-compose.yml -f docker-compose.gpu.yml up -d --build"
log "转码模式（默认 auto）：.env 里 VIDEO_TRANSCODE_HW=auto|cpu|nvenc"
if [[ "${NEED_REBOOT:-0}" -eq 1 ]]; then
  log ""
  log "*** 需要重启系统后 nvidia-smi / Docker GPU 才会完全生效：sudo reboot ***"
fi
