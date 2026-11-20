# 分享页域名存库并由 yt-dlp 统一解析

**已被 [`0025-all-sources-via-ytdlp-playlists.md`](0025-all-sources-via-ytdlp-playlists.md) 取代。**

曾用 `share_host` 表决定哪些主机走 yt-dlp。现已改为来源地址一律走 yt-dlp，并删除该配置。库中若仍残留 `share_host` 表，可手工 `DROP TABLE`；Hibernate `ddl-auto=update` 不会自动删除。
