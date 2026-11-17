# 办公文件由 ONLYOFFICE 直接只读预览

PDF、docx、xlsx、pptx 由 ONLYOFFICE Document Server 直接打开，Android、iOS 和网页使用同一份预览配置。服务端不转码，也不生成额外的 PDF 副本。原件保留在对象存储中，文件内容不可替换。

Document Server 以只读模式打开文件，关闭编辑、审阅、表单填写、评论、下载和打印权限。预览失败时文件仍在，重新打开即可重试，不需要重新上传。ONLYOFFICE 使用独立的 JWT 密钥；原件读取地址携带短时令牌。

## Considered Options

- 在每个客户端里解析办公文件：同一份 docx 要在 Android 和 iOS 上各做一遍，显示也会不一致。
- 转成 PDF 后预览：会多存一份文件，且预览配置和再次生成流程都要由应用维护。

## Consequences

Docker 部署需要运行 ONLYOFFICE Document Server，并为 API 与 Document Server 配置相同的 JWT 密钥。浏览器必须能访问配置中的 Document Server 地址；Document Server 必须能访问 API 提供的短时原件读取地址。ONLYOFFICE 与 API 共用单独的 Docker 网络，使 Document Server 不直接连接数据库和对象存储。仅在 Document Server 容器中允许访问私有地址，以便读取 API 的内部地址；外部用户只能通过需要登录的预览配置取得短时令牌。
