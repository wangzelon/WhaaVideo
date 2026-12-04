# 转码使用服务器上的 ffmpeg

视频在自己的服务器上用 ffmpeg 转成 HLS，原件和 HLS 都留在自己的对象存储里。视频字节不发给第三方转码服务。

## Considered Options

- 云厂商转码：少维护 ffmpeg，但原件要离开自己的对象存储，格式支持也跟着厂商走。

## Consequences

运行 API 的机器上要有 ffmpeg。转码是这个进程里的后台作业。默认优先 NVIDIA NVENC，失败回退 `libx264`（见 `0028-nvenc-with-cpu-fallback.md`）；无 GPU 时仍会占这台机器的 CPU。
