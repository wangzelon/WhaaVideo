# Docker 部署

日常「改完代码如何重建 / 重启」以仓库根目录 [`README.md`](../README.md) 为准。本文补充环境变量与改 `.env` 的注意点。

`docker-compose.yml` 里不写死任何口令和账号名：数据库、对象存储、首次创建的管理员、ONLYOFFICE 的签名密钥都从 `.env` 读。仓库里只有模板 `.env.example`，真正的 `.env` 被 `.gitignore` 忽略。

带 `Set ... in .env` 提示的字段是必填项，忘了填 `docker compose config` 就会直接报错，不会带着空口令把容器拉起来。

## 变量

| 变量 | 用途 | 默认值 |
| --- | --- | --- |
| `POSTGRES_USER` / `POSTGRES_PASSWORD` / `POSTGRES_DB` | 数据库账号、口令和库名（口令必填） | `whaa` / 必填 / `whaavideo` |
| `POSTGRES_PORT` | 数据库映射到宿主机的端口 | `5432` |
| `MINIO_ROOT_USER` / `MINIO_ROOT_PASSWORD` | MinIO 的根账号，同时也是 API 访问对象存储的 access key / secret key（口令必填） | `whaa` / 必填 |
| `MINIO_IMAGE` | 对象存储镜像。MinIO 官方镜像已下架，默认用兼容分支 `pgsty/silo`；Docker Hub 拉不动时改成可用的镜像源前缀 | `pgsty/silo:latest` |
| `STORAGE_BUCKET` | 存放文件字节的桶 | `whaavideo` |
| `MINIO_PORT` / `MINIO_CONSOLE_PORT` | MinIO 的 S3 端口和控制台端口 | `19000` / `19001` |
| `STORAGE_REGION` | 对象存储区域 | `us-east-1` |
| `BOOTSTRAP_LOGIN_NAME` / `BOOTSTRAP_PASSWORD` | 首次启动时创建的管理员（口令必填） | `admin` / 必填 |
| `ONLYOFFICE_JWT_SECRET` | API 与 Document Server 共用的签名密钥（必填） | 必填 |
| `WHAA_ONLYOFFICE_PUBLIC_URL` | 浏览器访问 Document Server 的地址 | `http://localhost:8081` |
| `ONLYOFFICE_PORT` | Document Server 映射到宿主机的端口 | `8081` |
| `API_PORT` / `WEB_PORT` | 后端和网页映射到宿主机的端口。管理后台在根路径，手机页在同一端口的 `/h5/` | `8080` / `5173` |
| `MAX_UPLOAD_FILE_SIZE` / `MAX_UPLOAD_REQUEST_SIZE` | 单个文件与单次请求的上传上限 | `5GB` |
| `FFMPEG_PATH` / `VIDEO_TRANSCODE_TIMEOUT_MINUTES` | 转码用的 ffmpeg 路径和超时 | `ffmpeg` / `1440` |
| `VIDEO_TRANSCODE_HW` | 转码硬件：`auto`（先 NVENC，失败回退 CPU）/ `cpu` / `nvenc` | `auto` |
| `YTDLP_PATH` | 来源解析用的 yt-dlp 路径（镜像内为 `yt-dlp_linux` 独立包；列表每次最多 100 条） | `yt-dlp` |
| `YTDLP_COOKIES_PATH` | yt-dlp Netscape Cookie 文件路径（管理员在网页上传；Docker 默认落在 `api-data` 卷） | `/app/data/ytdlp-cookies.txt` |
| `YTDLP_DOWNLOAD_DIR` | yt-dlp 断点续传缓存目录（Docker 默认落在 `api-data` 卷） | `/app/data/ytdlp-downloads` |
| `YTDLP_DOWNLOAD_TIMEOUT_MINUTES` | 单条地址 yt-dlp 下载超时（分钟） | `120` |
| `SOURCE_EXECUTION_CONCURRENCY` | 同时执行的来源数上限（1–32） | `5` |
| `SOURCE_DOWNLOAD_CONCURRENCY` | 同一来源内并行下载数（1–3） | `3` |
| `ARTICLE_SUMMARY_BASE_URL` / `ARTICLE_SUMMARY_API_KEY` / `ARTICLE_SUMMARY_MODEL` | 文章来源的总结接口，兼容 OpenAI `chat/completions`。留空则保存读取到的全文 | 空 / 空 / `gpt-4o-mini` |
| `ARTICLE_FONT_PATH` | 文章 PDF 使用的中文字体。镜像内默认是文泉驿微米黑 | `/usr/share/fonts/truetype/wqy/wqy-microhei.ttc` |
| `DEBUG_PORT` | 仅配合 `docker-compose.debug.yml`：宿主机 JDWP 端口 | `5005` |

上传由 nginx 转给 API：`web/nginx.conf` 里 `client_max_body_size` 固定为 5g，并关掉了请求缓冲（`proxy_request_buffering off`），大文件不会先整段落盘再转发。把 `MAX_UPLOAD_*` 调大于 5g 时，要同步改这个值再重建 web 镜像。

## NVIDIA GPU 转码（可选）

无 GPU 时保持普通 `docker compose up` 即可，`VIDEO_TRANSCODE_HW=auto` 会自动走 CPU。

要用 NVENC：

1. 在 Ubuntu 宿主机执行一键脚本（需 sudo，装完驱动后通常要重启）：

```bash
sudo bash scripts/install-nvidia-ubuntu.sh
```

脚本会安装推荐的 NVIDIA 专有驱动、NVIDIA Container Toolkit，并配置 Docker 的 NVIDIA runtime；最后用 `nvidia-smi` 和（若已装 Docker）`docker --gpus all` 做冒烟检查。

2. 重启后再用 GPU 叠加文件启动：

```bash
docker compose -f docker-compose.yml -f docker-compose.gpu.yml up -d --build
```

3. 确认容器能看到 GPU：

```bash
docker compose -f docker-compose.yml -f docker-compose.gpu.yml exec api nvidia-smi
docker compose -f docker-compose.yml -f docker-compose.gpu.yml exec api ffmpeg -hide_banner -encoders | grep nvenc
```

说明：默认 `docker-compose.yml` **不**强制挂 GPU，避免无卡机器起不来；只有叠加上面的 `docker-compose.gpu.yml` 才会透传设备。

## 改过 `.env` 之后

`docker compose up -d` 会按新值重建受影响的容器，但有些值在第一次启动后已经写进数据卷，改了就进不去：

- **`POSTGRES_PASSWORD` / `POSTGRES_DB` / `POSTGRES_USER`**：口令和库名只在数据卷第一次初始化时生效。要换口令得先进库改账号（`ALTER USER ... WITH PASSWORD ...`），或者删掉 `postgres` 卷重新开始。
- **`MINIO_ROOT_USER` / `MINIO_ROOT_PASSWORD`**：同理，MinIO 只在首次初始化时使用；换了以后 API 会拿新凭据去连旧桶，需要同步在 MinIO 里改，或者重建 `minio` 卷。
- **`BOOTSTRAP_LOGIN_NAME` / `BOOTSTRAP_PASSWORD`**：只在库里没有管理员时用来创建一个，之后以数据库里的为准。
- **`ONLYOFFICE_JWT_SECRET`**：改完 API 和 Document Server 都会用新密钥，两边一致就行，已打开过的预览需要重新打开。

## 端口

```
管理后台  http://localhost:${WEB_PORT}        5173
手机页    http://localhost:${WEB_PORT}/h5/    5173
API       http://localhost:${API_PORT}        8080
ONLYOFFICE http://localhost:${ONLYOFFICE_PORT} 8081
MinIO S3  http://localhost:${MINIO_PORT}      19000
MinIO 控制台 http://localhost:${MINIO_CONSOLE_PORT} 19001
数据库    localhost:${POSTGRES_PORT}          5432
```

端口被别的项目占用时，改 `.env` 里的端口即可，不需要动 `docker-compose.yml`。
