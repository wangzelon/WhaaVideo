# 办公预览由服务端生成只读页

PDF、docx、xlsx、pptx 的预览由服务端生成只读页面，Android、iOS 和网页都打开该页。手机不解析这些格式，也不在客户端安装 Office。PDF 直接预览。docx、xlsx、pptx 先转成 PDF 再预览，预览里不能筛选表格，也不能编辑。转 PDF 失败时文件仍在，管理员可以再次生成预览，不重新上传。

## Considered Options

- 在每个客户端里解析办公文件：同一份 docx 要在 Android 和 iOS 上各做一遍，显示也会不一致。
- 可编辑的在线 Office：第一版只需要看，编辑器会把预览变成另一套文档系统。
