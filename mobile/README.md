# WhaaVideo Flutter 客户端

本目录包含 Flutter 手机客户端：登录并安全保存 token、小红书式首页瀑布流浏览全库最新文件、资源库逐层浏览目录、首页全局搜索、通过 ONLYOFFICE 预览办公文件、直接看图片和纯文本，以及播放服务端生成的 HLS 视频。管理员账号在同一个应用里维护库：底栏中间上传文件与视频、资源库内维护目录、维护页管理来源与账号。普通账号只看到首页、资源库与「我的」。

## 底栏

- **首页**：双列卡片，文件名为标题；下拉刷新与滑到底分页加载（`GET /files`）；顶栏搜索文件名或标签。
- **资源库**：根层只显示一级目录；进入目录后显示该层的下级目录和文件。管理员可在此新建目录、上传到当前目录，以及对目录/文件改名、移动、删除等。
- **上传**（仅管理员）：选择目录后挑选本地文件或视频入库。
- **维护**（仅管理员）：来源、账号管理。
- **我的**：显示登录名与账号类型，可改服务器地址、退出登录。

## 运行

已生成 Android/iOS 工程。需要安装 Flutter SDK 后，在本目录运行：

```sh
flutter pub get
flutter run --dart-define=WHAA_API_BASE_URL=http://10.0.2.2:8080
```

Android 的主 manifest 打开了 `usesCleartextTraffic`，所以 release 包也能连局域网里的 `http://192.168.x.x:8080`；对外部署仍建议用 HTTPS。iOS 模拟器可使用 `http://localhost:8080`，`NSAllowsLocalNetworking` 只为本地调试保留 ATS 例外；真机如果被 ATS 拦住，需要在 `Info.plist` 里再加一条例外。

## 打包 APK（默认带上本机 IP）

在 `mobile` 目录执行：

```sh
./build-apk.sh
```

Windows 也可用：

```powershell
.\build-apk.ps1
```

脚本会探测本机局域网 IP（优先以太网 / Wi-Fi），并以  
`--dart-define=WHAA_API_BASE_URL=http://<本机IP>:8080` 打 release 包。产物在  
`build/app/outputs/flutter-apk/app-release.apk`。手机首次安装、且尚未改过服务器设置时，就会请求这个地址。

也可手动指定：

```sh
./build-apk.sh --host 192.168.1.10
./build-apk.sh --port 8080
./build-apk.sh --api-base-url http://192.168.1.10:8080
```

```powershell
.\build-apk.ps1 -ServerHost 192.168.1.10
.\build-apk.ps1 -Port 8080
.\build-apk.ps1 -ApiBaseUrl http://192.168.1.10:8080
```

## 服务器地址

服务端地址不用重新打包：登录页底部的「服务器：…」和「我的」里的「服务器设置」都会打开设置页。填 IP（或域名）和端口，选 HTTP 或 HTTPS，可以先点「测试连接」确认那台服务器有回应，再保存。地址保存在手机上（`flutter_secure_storage`，键 `api-base-url`），之后所有请求、预览和播放都用它。

`--dart-define=WHAA_API_BASE_URL=...` 只是默认值：没改过设置时用的就是它，设置页里的「恢复默认」会退回这个值。换到另一台服务器会结束当前登录并要求重新登录，因为 token 属于原来那台服务器。

## 登录与错误提示

登录请求带超时；口令错误显示「登录名或口令不正确」，连不上服务器显示「无法连接服务器，请稍后重试」，不会一直转圈。恢复已保存登录时若连服失败，会给出重试或返回登录，而不是空转加载。

## 维护与账号

管理员的上传入口在底栏正中；来源与账号管理在「维护」页。资源库顶栏提供当前目录相关维护。文件和目录右侧的菜单提供写标签、改名、移动、下载原件和删除。普通账号看不到这些入口，服务端也会拒绝对应的请求。

上传和下载走一条很小的平台通道 `whaa/mobile_files`（`lib/local_files.dart`），没有引入额外的插件依赖。上传时挑选的文件由 Android 的系统文件选择器或 iOS 的文档选择器复制到应用缓存，客户端再以流的方式上传，文件名保持本地文件名。下载的原件在 Android 10 及以上写入公共「下载」目录，更早的 Android 写入应用自己的下载目录；iOS 写入应用的 Documents 目录，因为 `Info.plist` 打开了 `UIFileSharingEnabled`，「文件」App 里能看到它。

来源页创建、修改、执行和删除来源。类型可以是视频或文章：视频仍经 yt-dlp 入库，文章读取网页正文并总结成 PDF 或 Word。周期以小时填写且不得短于 1 小时。来源执行时页面会轮询，执行结束后显示这次入库的数量，以及没有拿到的地址。账号管理页创建账号、改登录名和类型、重设口令、停用和启用；改动自己凭据后当前登录会结束并要求重新登录。

## 界面说明

搜索只在输入非空文字后请求服务器，结果匹配文件名或标签。办公文件预览通过内嵌 WebView 加载 ONLYOFFICE；`WHAA_ONLYOFFICE_PUBLIC_URL` 必须能从手机访问，远程使用时应配置 HTTPS。视频播放使用登录 token 请求鉴权的 HLS 清单和分片，转码完成后才可播放。首页图片卡片通过鉴权的 `/files/{id}/inline` 拉取，其它类型用占位图。

当前 Compose 配置使用 ONLYOFFICE Community Edition，手机内会以桌面编辑器布局打开文档。ONLYOFFICE 的触屏优化 `type: mobile` 仅供 Developer/Enterprise 商业版使用；不能只在客户端改这个字段，因为预览配置带有服务端签名。
