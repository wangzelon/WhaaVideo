# 转码优先 NVENC，失败回退 CPU

视频编码默认先走 NVIDIA NVENC（`h264_nvenc`），解码、缩放、AAC 与 HLS 封装仍在 CPU。`WHAA_VIDEO_TRANSCODE_HW=auto` 时 NVENC 失败则自动用 `libx264` 重试；也可强制 `cpu` 或 `nvenc`。

## Considered Options

- 始终 CPU（`libx264`）：无 GPU 依赖，但长视频占满主机 CPU。
- 强制 NVENC：无卡或驱动缺失时整单失败，运维成本高。
- 全链路 CUDA 解码 + `scale_cuda`：更快，但对滤镜与像素格式更脆，第一版不做。

## Consequences

API 镜像使用带 NVENC 的 jellyfin-ffmpeg。要真正走 GPU，宿主机需 NVIDIA 驱动与 Container Toolkit，并用 `docker-compose.gpu.yml` 透传设备。无 GPU 时 `auto` 回退 CPU，服务仍可转码。
