# WhaaVideo Flutter 客户端

本目录包含 Flutter 手机客户端：登录并安全保存 token、显示全库最新文件、逐层浏览目录、按文件名或标签搜索、通过 ONLYOFFICE 预览办公文件，以及播放服务端生成的 HLS 视频。下拉刷新和退出也已支持。管理员维护文件和来源、管理账号属于后续任务。

## 运行

已生成 Android/iOS 工程。需要安装 Flutter SDK 后，在本目录运行：

```sh
flutter pub get
flutter run --dart-define=WHAA_API_BASE_URL=http://10.0.2.2:8080
```

Android 仅在 debug manifest 中允许 HTTP，便于模拟器连接宿主机；release 构建应使用 HTTPS。iOS 模拟器可使用 `http://localhost:8080`，`NSAllowsLocalNetworking` 只为本地调试保留 ATS 例外。真机使用可访问的 HTTPS 地址。生产环境应使用 HTTPS。

搜索只在输入非空文字后请求服务器，结果匹配文件名或标签。办公文件预览通过内嵌 WebView 加载 ONLYOFFICE；`WHAA_ONLYOFFICE_PUBLIC_URL` 必须能从手机访问，远程使用时应配置 HTTPS。视频播放使用登录 token 请求鉴权的 HLS 清单和分片，转码完成后才可播放。

当前 Compose 配置使用 ONLYOFFICE Community Edition，手机内会以桌面编辑器布局打开文档。ONLYOFFICE 的触屏优化 `type: mobile` 仅供 Developer/Enterprise 商业版使用；不能只在客户端改这个字段，因为预览配置带有服务端签名。
