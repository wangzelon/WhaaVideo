# Builds a release APK whose compiled-in default API address is this machine's
# LAN IP (or an address you pass in). Phones that never opened server settings
# will talk to that host.
#
# Examples:
#   .\build-apk.ps1
#   .\build-apk.ps1 -Port 8080
#   .\build-apk.ps1 -ServerHost 192.168.1.10
#   .\build-apk.ps1 -ApiBaseUrl http://192.168.1.10:8080

[CmdletBinding()]
param(
    [string]$ServerHost,
    [int]$Port = 8080,
    [string]$Scheme = 'http',
    [string]$ApiBaseUrl
)

$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot

function Get-LanIPv4 {
    $candidates = Get-NetIPAddress -AddressFamily IPv4 -ErrorAction SilentlyContinue |
        Where-Object {
            $_.IPAddress -notlike '127.*' -and
            $_.IPAddress -notlike '169.254.*' -and
            $_.PrefixOrigin -ne 'WellKnown'
        }

    $preferred = $candidates | Where-Object {
        $alias = $_.InterfaceAlias
        $alias -notmatch 'WSL|Hyper-V|vEthernet|Loopback|蓝牙|Bluetooth|Virtual' -and
        $alias -notlike '本地连接*' -and
        ($_.PrefixOrigin -eq 'Dhcp' -or $alias -match '以太网|Ethernet|Wi-?Fi|WLAN|无线')
    } | Sort-Object {
        if ($_.InterfaceAlias -match '以太网|Ethernet') { 0 }
        elseif ($_.InterfaceAlias -match 'Wi-?Fi|WLAN|无线') { 1 }
        else { 2 }
    }, IPAddress

    if ($preferred) {
        return $preferred[0].IPAddress
    }
    if ($candidates) {
        return ($candidates | Sort-Object IPAddress)[0].IPAddress
    }
    return $null
}

if (-not $ApiBaseUrl) {
    if (-not $ServerHost) {
        $ServerHost = Get-LanIPv4
        if (-not $ServerHost) {
            throw '没有找到可用的本机局域网 IP，请用 -ServerHost 或 -ApiBaseUrl 指定。'
        }
    }
    if ($Scheme -ne 'http' -and $Scheme -ne 'https') {
        throw 'Scheme 只能是 http 或 https。'
    }
    $ApiBaseUrl = "${Scheme}://${ServerHost}:${Port}"
}

Write-Host "默认 API 地址: $ApiBaseUrl"
flutter pub get
flutter build apk --release --dart-define="WHAA_API_BASE_URL=$ApiBaseUrl"

$apk = Join-Path $PSScriptRoot 'build\app\outputs\flutter-apk\app-release.apk'
Write-Host "APK: $apk"
Write-Host "未改过服务器设置的安装包会默认请求 $ApiBaseUrl"
