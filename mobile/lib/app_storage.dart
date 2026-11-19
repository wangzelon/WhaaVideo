import 'package:flutter_secure_storage/flutter_secure_storage.dart';

import 'server_address.dart';

/// The things the phone keeps between starts: the server address, the login
/// token, and the login name shown on the profile tab.
const appStorage = FlutterSecureStorage();

const loginTokenKey = 'login-token';
const loginNameKey = 'login-name';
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

Future<String?> readLoginName() => appStorage.read(key: loginNameKey);

Future<void> saveLoginName(String loginName) =>
    appStorage.write(key: loginNameKey, value: loginName);

Future<void> clearLoginName() => appStorage.delete(key: loginNameKey);
