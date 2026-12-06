# WhaaVideo

组织内共享影音与文档库：Spring Boot API + Vue 管理端 + Flutter 客户端，用 Docker Compose 一键跑依赖与服务。

更细的环境变量说明见 [`docs/deployment.md`](docs/deployment.md)。领域术语见 [`GLOSSARY.md`](GLOSSARY.md)。

---

## 日常：改完代码怎么部署

在项目根目录操作（已有 `.env` 的前提下）。

### 只改了后端（Java / `Dockerfile`）

需要重建 **api** 镜像，否则容器还是旧 jar：

```powershell
docker compose up -d --build api
```

本机要远程调试 API 时（JDWP `5005`）：

```powershell
docker compose -f docker-compose.yml -f docker-compose.debug.yml up -d --build api
```

### 只改了管理端网页（`web/`）或手机页（`h5/`）

```powershell
docker compose up -d --build web
```

### 前后端都改了 / 不确定

```powershell
docker compose up -d --build
```

### 没改代码，只想重启进程

```powershell
docker compose restart api
# 或
docker compose restart web
```

`restart` **不会**带上新代码；改过源码一定要用 `--build`。

### 看是否起来、查错误

```powershell
docker compose ps
docker compose logs -f api
docker compose logs -f web
```

API 正常时日志里会出现 `Started WhaaVideoApplication`。

---

## 首次部署

```powershell
Copy-Item .env.example .env
# 编辑 .env：把带 change-me / 必填的口令改掉
# 可用：openssl rand -hex 32
docker compose up -d --build
```

打开管理后台：`http://localhost:5173`（端口以 `.env` 里 `WEB_PORT` 为准）。  
手机页在同一端口：`http://localhost:5173/h5/`。  
默认管理员登录名 / 口令来自 `.env` 的 `BOOTSTRAP_LOGIN_NAME` / `BOOTSTRAP_PASSWORD`（库里已有管理员后不再用这两项覆盖）。

---

## 改代码后，数据库会怎样

- 使用 `spring.jpa.hibernate.ddl-auto=update`：**新实体会在 API 启动时自动建表 / 改列**，一般不用手写 SQL。
- 来源一律走 yt-dlp；播放列表 / 频道单次最多入库 **100** 条。文章来源读取网页正文，总结成 PDF 或 Word 后入库，单次最多 **30** 篇。
- 若库里还留着旧的 `share_host` 表，可手工删除（应用不再使用）：

```powershell
docker compose exec postgres psql -U whaa -d whaavideo -c "DROP TABLE IF EXISTS share_host;"
```

用户 / 库名以你的 `.env` 为准（示例默认 `whaa` / `whaavideo`）。

---

## 常用地址（默认端口）

| 服务 | 地址 |
| --- | --- |
| 管理后台 | http://localhost:5173 |
| 手机页 | http://localhost:5173/h5/ |
| API | http://localhost:8080 |
| ONLYOFFICE | http://localhost:8081 |
| MinIO 控制台 | http://localhost:19001 |
| PostgreSQL | localhost:5432 |
| API 远程调试（debug compose） | localhost:5005 |

端口冲突时只改 `.env`，不必改 `docker-compose.yml`。

---

## 镜像里带了什么工具

API 镜像（根目录 `Dockerfile`）内置：

- **ffmpeg**（jellyfin-ffmpeg）：视频转码；优先 NVIDIA NVENC，失败回退 `libx264`
- **yt-dlp**：来源解析与下载（支持单视频、列表嗅探；可选 Cookie）

验证：

```powershell
docker compose exec api yt-dlp --version
docker compose exec api ffmpeg -version
```

路径可用 `.env` 的 `YTDLP_PATH` / `FFMPEG_PATH` / `YTDLP_COOKIES_PATH` 覆盖。  
转码硬件：`VIDEO_TRANSCODE_HW=auto|cpu|nvenc`（默认 `auto`）。  
要用 GPU：先 `sudo bash scripts/install-nvidia-ubuntu.sh`，再  
`docker compose -f docker-compose.yml -f docker-compose.gpu.yml up -d --build`（详见 [`docs/deployment.md`](docs/deployment.md)）。  
需要登录的分享页：在网页「数据来源 → yt-dlp Cookie」上传 Netscape `cookies.txt`（Docker 卷 `api-data` 持久化）。文章来源不使用这份 Cookie。总结接口和 PDF 字体见 [`docs/deployment.md`](docs/deployment.md) 的 `ARTICLE_SUMMARY_*`、`ARTICLE_FONT_PATH`。

---

## 构建失败时

`docker compose ... --build` 若卡在 `apt-get`（exit 100），多半是网络抖动或镜像源 403，再执行一次即可。api 镜像用阿里云 Ubuntu 源，并用阿里云 PyPI 安装 `yt-dlp`（不再从 GitHub 拉二进制）。

确认当前跑的是新镜像：

```powershell
docker compose images api
docker compose logs api --tail 50
```

---

## 远程调试注意

```powershell
docker compose -f docker-compose.yml -f docker-compose.debug.yml up -d --build api
```

IDE 用 Remote JVM Debug 连 `localhost:5005`（或 `.env` 的 `DEBUG_PORT`）。  
用完后改回普通方式，避免调试口一直暴露：

```powershell
docker compose up -d api
```

---

## 改 `.env` 之后

多数变量：`docker compose up -d` 会按新值重建容器。

下列项在**数据卷首次初始化后**改 `.env` 不会自动进库 / MinIO，需进服务改或清卷重来（清卷会丢数据）：

- `POSTGRES_*`
- `MINIO_ROOT_*`
- `BOOTSTRAP_*`（仅首次无管理员时创建）

详见 [`docs/deployment.md`](docs/deployment.md)。
