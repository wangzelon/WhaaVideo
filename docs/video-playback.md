# 视频播放部署

API 容器内需要安装 FFmpeg 与 yt-dlp。仓库 Dockerfile 已安装带 NVENC 的 `jellyfin-ffmpeg`（命令仍为 `ffmpeg`）和 `yt-dlp`，本地运行 Spring Boot 时也需要把它们放进 `PATH`；可用 `WHAA_FFMPEG_PATH` / `WHAA_YTDLP_PATH` 指定可执行文件位置。

上传视频后，单线程后台队列会从对象存储读取原件，生成 H.264/AAC 的 VOD HLS。画面保持宽高比，不裁剪，最长边不超过 1080；原件保留。应用重启后会重新排队仍处于转码中的视频。默认转码超时为 24 小时，可通过 `WHAA_VIDEO_TRANSCODE_TIMEOUT_MINUTES` 调整。

硬件加速由 `WHAA_VIDEO_TRANSCODE_HW`（`.env` 里 `VIDEO_TRANSCODE_HW`）控制：`auto`（默认）先 `h264_nvenc`，失败回退 `libx264`；`cpu` 只用软件编码；`nvenc` 只用 GPU 且不回退。解码、缩放与 AAC 始终在 CPU。要让容器用上 GPU，见 [deployment.md](deployment.md) 的 NVIDIA 一节。

播放清单和分片通过 API 提供，并要求有效登录。网页用 hls.js 读取 HLS 资源，并按可用带宽尽量多预缓冲（最长约 15 分钟前向缓冲）；分片响应允许短时私有缓存。手机端打开后自动开始播放以拉满缓冲，并显示已缓冲百分比。正在转码和失败的视频不能播放。失败详情只对管理员账号返回，管理员可以使用“重新转码”。重试不会重新上传原件或改变入库时间。新转码分片约 4 秒一段（已转好的旧片仍是原来的时长）。
