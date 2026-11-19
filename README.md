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

### 只改了管理端网页（`web/`）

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
分享域名种子写入时会有：`Seeded N default share hosts`（仅 `share_host` 表为空时）。

---

## 首次部署

```powershell
Copy-Item .env.example .env
# 编辑 .env：把带 change-me / 必填的口令改掉
# 可用：openssl rand -hex 32
docker compose up -d --build
```

打开网页：`http://localhost:5173`（端口以 `.env` 里 `WEB_PORT` 为准）。  
默认管理员登录名 / 口令来自 `.env` 的 `BOOTSTRAP_LOGIN_NAME` / `BOOTSTRAP_PASSWORD`（库里已有管理员后不再用这两项覆盖）。

---

## 改代码后，数据库会怎样

- 使用 `spring.jpa.hibernate.ddl-auto=update`：**新实体会在 API 启动时自动建表 / 改列**（例如 `share_host`），一般不用手写 SQL。
- **分享域名种子**：`BootstrapShareHosts` 仅在 `share_host` **为空**时写入默认域名；表里已有数据不会覆盖你的增删改。
- 种子与表是否生效，可进库确认：

```powershell
docker compose exec postgres psql -U whaa -d whaavideo -c "\dt share_host" -c "SELECT COUNT(*) FROM share_host;"
```

用户 / 库名以你的 `.env` 为准（示例默认 `whaa` / `whaavideo`）。

---

## 常用地址（默认端口）

| 服务 | 地址 |
| --- | --- |
| 网页 | http://localhost:5173 |
| API | http://localhost:8080 |
| ONLYOFFICE | http://localhost:8081 |
| MinIO 控制台 | http://localhost:19001 |
| PostgreSQL | localhost:5432 |
| API 远程调试（debug compose） | localhost:5005 |

端口冲突时只改 `.env`，不必改 `docker-compose.yml`。

---

## 镜像里带了什么工具

API 镜像（根目录 `Dockerfile`）内置：

- **ffmpeg**：视频转码
- **yt-dlp**：公开分享页下载（安装的是自带运行时的 `yt-dlp_linux`，不依赖系统 Python 版本）

验证：

```powershell
docker compose exec api yt-dlp --version
docker compose exec api ffmpeg -version
```

路径可用 `.env` 的 `YTDLP_PATH` / `FFMPEG_PATH` 覆盖（一般保持默认即可）。

分享页走哪些域名：库表 `share_host`，在网页「数据来源 → 分享页域名」维护。

---

## 构建失败时

`docker compose ... --build` 若卡在 `apt-get` / 下载 `yt-dlp`（exit 100），多半是网络抖动，再执行一次同一条 `--build` 命令即可。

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
