# 办公文件预览部署

网页中的 PDF、DOCX、XLSX 和 PPTX 预览由 ONLYOFFICE Document Server 提供。预览配置使用只读权限，Document Server 从 API 的短时地址读取原件。

## Docker Compose

1. 复制 `.env.example` 为 `.env`。
2. 将 `ONLYOFFICE_JWT_SECRET` 设置为随机生成的长密钥。Windows PowerShell 可以用以下命令生成：

   ```powershell
   $bytes = New-Object byte[] 32
   $rng = [Security.Cryptography.RandomNumberGenerator]::Create()
   $rng.GetBytes($bytes)
   [BitConverter]::ToString($bytes).Replace('-', '').ToLowerInvariant()
   ```

3. 让浏览器可访问 `WHAA_ONLYOFFICE_PUBLIC_URL`。本机默认值是 `http://localhost:8081`；远程部署应改为浏览器可访问的 HTTPS 地址。
4. 运行 `docker compose up --build`。

API 与 ONLYOFFICE Document Server 使用同一 JWT 密钥。密钥保存在未纳入版本控制的 `.env` 文件中。Document Server 与 API 通过独立 Docker 网络互通，不直接连接数据库或对象存储。API 会校验 ONLYOFFICE 对原件请求签发的 JWT，避免浏览器直接读取原件。
