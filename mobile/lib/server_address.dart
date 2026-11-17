/// The address the phone talks to. It is chosen on the phone instead of being
/// compiled in, so the same build works for the emulator, a phone on the office
/// network and a deployed server.
///
/// The build still carries a default: pass
/// `--dart-define=WHAA_API_BASE_URL=http://192.168.1.10:8080` to change it.
const defaultApiBaseUrl = String.fromEnvironment(
  'WHAA_API_BASE_URL',
  defaultValue: 'http://10.0.2.2:8080',
);

/// A server address made of a scheme, a host and an optional port.
class ServerAddress {
  const ServerAddress({required this.scheme, required this.host, this.port});

  /// `http` or `https`.
  final String scheme;
  final String host;
  final int? port;

  /// Reads an address that was written by [baseUrl] or handed in at build time.
  /// A value that cannot be read falls back to the built-in default instead of
  /// leaving the app without a server.
  factory ServerAddress.fromUrl(String value) {
    final uri = Uri.tryParse(value.trim());
    if (uri == null || uri.host.isEmpty) {
      final fallback = Uri.parse(defaultApiBaseUrl);
      return ServerAddress(
        scheme: fallback.scheme == 'https' ? 'https' : 'http',
        host: fallback.host,
        port: fallback.hasPort ? fallback.port : null,
      );
    }
    return ServerAddress(
      scheme: uri.scheme == 'https' ? 'https' : 'http',
      host: uri.host,
      port: uri.hasPort ? uri.port : null,
    );
  }

  /// The value every request is built on, such as `http://192.168.1.10:8080`.
  String get baseUrl => port == null ? '$scheme://$host' : '$scheme://$host:$port';

  /// Why the host cannot be used, or null when it can.
  static String? validateHost(String host) {
    final value = host.trim();
    if (value.isEmpty) return '请填写服务器地址';
    if (value.contains(RegExp(r'\s'))) return '服务器地址里不能有空格';
    if (value.contains('://') || value.contains('/')) {
      return '这里只填 IP 或域名，不要填 http://';
    }
    if (value.contains(':')) return '端口请填在下面的端口里';
    return null;
  }

  /// Why the port cannot be used, or null when it can. An empty port is
  /// allowed and means the default port of the scheme.
  static String? validatePort(String port) {
    final value = port.trim();
    if (value.isEmpty) return null;
    final parsed = int.tryParse(value);
    if (parsed == null || parsed < 1 || parsed > 65535) {
      return '端口要在 1 到 65535 之间';
    }
    return null;
  }
}
