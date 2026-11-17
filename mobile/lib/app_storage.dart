import 'package:flutter_secure_storage/flutter_secure_storage.dart';

import 'server_address.dart';

/// The two things the phone keeps between starts: the server address the user
/// chose and the login token it was issued by.
const appStorage = FlutterSecureStorage();

const loginTokenKey = 'login-token';
const serverBaseUrlKey = 'api-base-url';

Future<String> readServerBaseUrl() async {
  final stored = await appStorage.read(key: serverBaseUrlKey);
  if (stored == null || stored.trim().isEmpty) return defaultApiBaseUrl;
  return ServerAddress.fromUrl(stored).baseUrl;
}

Future<void> saveServerBaseUrl(String baseUrl) =>
    appStorage.write(key: serverBaseUrlKey, value: baseUrl);

Future<void> clearServerBaseUrl() => appStorage.delete(key: serverBaseUrlKey);

Future<String?> readLoginToken() => appStorage.read(key: loginTokenKey);

Future<void> saveLoginToken(String token) =>
    appStorage.write(key: loginTokenKey, value: token);

Future<void> clearLoginToken() => appStorage.delete(key: loginTokenKey);
