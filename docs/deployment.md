# Docker 部署

`docker-compose.yml` 里不写死任何口令和账号名：数据库、对象存储、首次创建的管理员、ONLYOFFICE 的签名密钥都从 `.env` 读。仓库里只有模板 `.env.example`，真正的 `.env` 被 `.gitignore` 忽略。

## 首次启动

```sh
cp .env.example .env
# 改掉里面的口令，可以这样生成随机值：
#   openssl rand -hex 32
docker compose up -d --build
```

带 `Set ... in .env` 提示的字段是必填项，忘了填 `docker compose config` 就会直接报错，不会带着空口令把容器拉起来。

## 远程调试 API

开发时可用 `docker-compose.debug.yml` 给 **api** 容器打开 JDWP（不是新服务，只是多映射调试口）：

```sh
docker compose -f docker-compose.yml -f docker-compose.debug.yml up -d api
```

IDE 用 Remote JVM Debug / Attach 连 `localhost:5005`（可用 `.env` 里的 `DEBUG_PORT` 改宿主机端口）。`suspend=n`，进程会先启动，连上调试器再下断点即可。用完后去掉 debug 文件再 `up`，不要把调试口暴露到公网。

## 变量

| 变量 | 用途 | 默认值 |
| --- | --- | --- |
| `POSTGRES_USER` / `POSTGRES_PASSWORD` / `POSTGRES_DB` | 数据库账号、口令和库名（口令必填） | `whaa` / 必填 / `whaavideo` |
| `POSTGRES_PORT` | 数据库映射到宿主机的端口 | `5432` |
| `MINIO_ROOT_USER` / `MINIO_ROOT_PASSWORD` | MinIO 的根账号，同时也是 API 访问对象存储的 access key / secret key（口令必填） | `whaa` / 必填 |
| `STORAGE_BUCKET` | 存放文件字节的桶 | `whaavideo` |
| `MINIO_PORT` / `MINIO_CONSOLE_PORT` | MinIO 的 S3 端口和控制台端口 | `19000` / `19001` |
| `STORAGE_REGION` | 对象存储区域 | `us-east-1` |
| `BOOTSTRAP_LOGIN_NAME` / `BOOTSTRAP_PASSWORD` | 首次启动时创建的管理员（口令必填） | `admin` / 必填 |
| `ONLYOFFICE_JWT_SECRET` | API 与 Document Server 共用的签名密钥（必填） | 必填 |
| `WHAA_ONLYOFFICE_PUBLIC_URL` | 浏览器访问 Document Server 的地址 | `http://localhost:8081` |
| `ONLYOFFICE_PORT` | Document Server 映射到宿主机的端口 | `8081` |
| `API_PORT` / `WEB_PORT` | 后端和网页映射到宿主机的端口 | `8080` / `5173` |
| `MAX_UPLOAD_FILE_SIZE` / `MAX_UPLOAD_REQUEST_SIZE` | 单个文件与单次请求的上传上限 | `5GB` |
| `FFMPEG_PATH` / `VIDEO_TRANSCODE_TIMEOUT_MINUTES` | 转码用的 ffmpeg 路径和超时 | `ffmpeg` / `1440` |
| `YTDLP_PATH` | 公开分享页解析用的 yt-dlp 路径（小红书/抖音/快手/B站/爱奇艺/腾讯/优酷） | `yt-dlp` |

上传由 nginx 转给 API：`web/nginx.conf` 里 `client_max_body_size` 固定为 5g，并关掉了请求缓冲（`proxy_request_buffering off`），大文件不会先整段落盘再转发。把 `MAX_UPLOAD_*` 调大于 5g 时，要同步改这个值再重建 web 镜像。

## 改过 `.env` 之后

`docker compose up -d` 会按新值重建受影响的容器，但有些值在第一次启动后已经写进数据卷，改了就进不去：

- **`POSTGRES_PASSWORD` / `POSTGRES_DB` / `POSTGRES_USER`**：口令和库名只在数据卷第一次初始化时生效。要换口令得先进库改账号（`ALTER USER ... WITH PASSWORD ...`），或者删掉 `postgres` 卷重新开始。
- **`MINIO_ROOT_USER` / `MINIO_ROOT_PASSWORD`**：同理，MinIO 只在首次初始化时使用；换了以后 API 会拿新凭据去连旧桶，需要同步在 MinIO 里改，或者重建 `minio` 卷。
- **`BOOTSTRAP_LOGIN_NAME` / `BOOTSTRAP_PASSWORD`**：只在库里没有管理员时用来创建一个，之后以数据库里的为准。
- **`ONLYOFFICE_JWT_SECRET`**：改完 API 和 Document Server 都会用新密钥，两边一致就行，已打开过的预览需要重新打开。

## 端口

```
网页      http://localhost:${WEB_PORT}        5173
API       http://localhost:${API_PORT}        8080
ONLYOFFICE http://localhost:${ONLYOFFICE_PORT} 8081
MinIO S3  http://localhost:${MINIO_PORT}      19000
MinIO 控制台 http://localhost:${MINIO_CONSOLE_PORT} 19001
数据库    localhost:${POSTGRES_PORT}          5432
```

端口被别的项目占用时，改 `.env` 里的端口即可，不需要动 `docker-compose.yml`。
