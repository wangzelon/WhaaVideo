# 手机端使用 Flutter

Android 和 iOS 是同一个 Flutter 应用。普通账号和管理员账号安装同一个包，管理员才看得到上传、修改、删除和来源。播放是 HLS，办公预览是服务端页面。两套原生界面会把同一套权限做成两个产品。

## Considered Options

- Kotlin 与 Swift 各写一套：系统播放器更直接，但目录、上传和来源要做两遍，第一版范围会加倍。
