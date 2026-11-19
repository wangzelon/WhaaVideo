# 视频播放部署

API 容器内需要安装 FFmpeg 与 yt-dlp。仓库 Dockerfile 已安装系统的 `ffmpeg` 和 `yt-dlp`，本地运行 Spring Boot 时也需要把它们放进 `PATH`；可用 `WHAA_FFMPEG_PATH` / `WHAA_YTDLP_PATH` 指定可执行文件位置。

上传视频后，单线程后台队列会从对象存储读取原件，生成 H.264/AAC 的 VOD HLS。画面保持宽高比，不裁剪，最长边不超过 1080；原件保留。应用重启后会重新排队仍处于转码中的视频。默认转码超时为 24 小时，可通过 `WHAA_VIDEO_TRANSCODE_TIMEOUT_MINUTES` 调整。

播放清单和分片通过 API 提供，并要求有效登录。网页用 hls.js 读取 HLS 资源；正在转码和失败的视频不能播放。失败详情只对管理员账号返回，管理员可以使用“重新转码”。重试不会重新上传原件或改变入库时间。
