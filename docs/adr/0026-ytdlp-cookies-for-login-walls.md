# yt-dlp 使用管理员上传的 Cookie 越过登录墙

部分分享页（如小红书）未登录无法解析。管理员可上传 Netscape 格式的 `cookies.txt`，API 在调用 yt-dlp 时附加 `--cookies`。Cookie 存本地数据卷，不入库、不写日志。付费墙与 DRM 仍不支持。使用 Cookie 有封号与泄露风险，由管理员自行权衡。

## Considered Options

- 继续禁止一切登录墙：公开页能下，但大量短链不可用。
- 服务端代登账号：凭证落在服务器，维护与风控成本更高。
- 管理员自备 Cookie 文件：与 yt-dlp 惯例一致，范围可控。
