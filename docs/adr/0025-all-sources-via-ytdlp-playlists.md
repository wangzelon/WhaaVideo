# 来源一律 yt-dlp，并支持列表嗅探

来源中的页面地址与直链每一行都交给 yt-dlp：先 `--flat-playlist` 嗅探条目，再对每条 `--no-playlist` 下载入库。播放列表 / 频道单次最多 100 条，超出截断并写入执行结果。同一来源内下载最多 3 路并行（`whaa.video.source-download-concurrency`，封顶 3）；解析与列表展开仍串行。不再用 `share_host` 做域名路由，相关实体、API 与管理端已删除。登录墙可用管理员 Cookie，见 `0026-ytdlp-cookies-for-login-walls.md`；付费墙与 DRM 仍不支持。

## Considered Options

- 保留 HTML 扫链 + 直链 GET，仅分享站走 yt-dlp：内网直链友好，但列表站与多平台维护成本高。
- 全走 yt-dlp 且一次下完整列表：频道可能上千条，执行过长。
- 全走 yt-dlp + 嗅探后逐条下载、上限 100：统一路径，列表可控。
