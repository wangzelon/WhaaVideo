import 'dart:async';
import 'dart:convert';
import 'dart:io';

import 'package:http/http.dart' as http;

import 'local_files.dart';

/// The HTTP interface of the WhaaVideo server, as used by the phone client.
///
/// Every call carries the login token. A 401 becomes a [MobileApiException]
/// with status 401 so callers can end the session; other failures carry a
/// message that can be shown to the user as is. Network hangs stop after
/// [_timeout] so the UI never spins forever.
class MobileApi {
  const MobileApi({required this.baseUrl, required this.token});

  final String baseUrl;
  final String token;

  /// Ordinary JSON calls. Kept short so a dead server does not freeze the UI.
  static const Duration _timeout = Duration(seconds: 12);

  /// Large multipart uploads (and waiting for the server to finish storing
  /// them). Must outlast a multi-gigabyte transfer on a phone network; nginx
  /// allows up to 600s of idle, so this budget is intentionally longer.
  static const Duration _uploadTimeout = Duration(minutes: 60);

  /// Opens a login and returns its token.
  static Future<String> login({
    required String baseUrl,
    required String loginName,
    required String password,
  }) async {
    final root = baseUrl.replaceFirst(RegExp(r'/+$'), '');
    try {
      final response = await http
          .post(
            Uri.parse('$root/logins'),
            headers: <String, String>{'Content-Type': 'application/json'},
            body: jsonEncode(<String, String>{
              'loginName': loginName,
              'password': password,
            }),
          )
          .timeout(_timeout);
      if (response.statusCode == 401 || response.statusCode == 400) {
        throw const MobileApiException(401, '登录名或口令不正确');
      }
      if (response.statusCode != 200) {
        throw MobileApiException(
          response.statusCode,
          '登录没有完成（${response.statusCode}）',
        );
      }
      final body = jsonDecode(response.body) as Map<String, dynamic>;
      final token = body['token'] as String?;
      if (token == null || token.isEmpty) {
        throw const MobileApiException(null, '服务器返回了无法识别的数据');
      }
      return token;
    } on MobileApiException {
      rethrow;
    } on TimeoutException {
      throw const MobileApiException(null, '无法连接服务器，请稍后重试');
    } on SocketException {
      throw const MobileApiException(null, '无法连接服务器，请稍后重试');
    } on http.ClientException {
      throw const MobileApiException(null, '无法连接服务器，请稍后重试');
    }
  }

  /// Checks that something answers at [baseUrl]. A login-protected answer means
  /// the server is reachable and is the library itself, which is what the app
  /// expects before anyone signs in.
  ///
  /// Returns null when the address works, or the reason it does not.
  static Future<String?> probe(String baseUrl) async {
    final root = baseUrl.replaceFirst(RegExp(r'/+$'), '');
    try {
      final response = await http
          .get(Uri.parse('$root/home'))
          .timeout(const Duration(seconds: 8));
      if (response.statusCode == 401 || response.statusCode == 403) return null;
      if (response.statusCode >= 200 && response.statusCode < 300) return null;
      return '服务器有回应，但不像是这个服务的地址（${response.statusCode}）';
    } catch (_) {
      return '连不上 $root，请检查 IP、端口和网络';
    }
  }

  /// Reads a plain text file as it was uploaded, decoded as UTF-8.
  Future<String> text(String path) async {
    final response = await _timed(
      () => http.get(_uri(path), headers: _authorization),
    );
    if (response.statusCode == 401) {
      throw const MobileApiException(401, '登录已过期，请重新登录');
    }
    if (response.statusCode != 200) {
      throw MobileApiException(
        response.statusCode,
        _messageFor(response.statusCode),
      );
    }
    return utf8.decode(response.bodyBytes, allowMalformed: true);
  }

  /// Ends this login on the server. Other phones and the web keep theirs.
  Future<void> endLogin() async {
    try {
      await _timed(
        () => http.delete(_uri('/logins/current'), headers: _authorization),
      );
    } catch (_) {
      // A login the server already forgot is already ended.
    }
  }

  String get _root => baseUrl.replaceFirst(RegExp(r'/+$'), '');

  Map<String, String> get _authorization => {'Authorization': 'Bearer $token'};

  Map<String, String> get _jsonHeaders => {
        'Authorization': 'Bearer $token',
        'Content-Type': 'application/json',
      };

  Uri _uri(String path, [Map<String, String>? queryParameters]) {
    final uri = Uri.parse('$_root$path');
    return queryParameters == null || queryParameters.isEmpty
        ? uri
        : uri.replace(queryParameters: queryParameters);
  }

  Future<Map<String, dynamic>> get(
    String path, {
    Map<String, String>? queryParameters,
  }) async {
    final response = await _timed(
      () => http.get(_uri(path, queryParameters), headers: _authorization),
    );
    return _read(response);
  }

  Future<Map<String, dynamic>> post(String path, {Object? body}) async {
    final response = await _timed(
      () => http.post(
        _uri(path),
        headers: _jsonHeaders,
        body: body == null ? null : jsonEncode(body),
      ),
    );
    return _read(response);
  }

  Future<Map<String, dynamic>> put(String path, {Object? body}) async {
    final response = await _timed(
      () => http.put(
        _uri(path),
        headers: _jsonHeaders,
        body: body == null ? null : jsonEncode(body),
      ),
    );
    return _read(response);
  }

  Future<Map<String, dynamic>> patch(String path, {Object? body}) async {
    final response = await _timed(
      () => http.patch(
        _uri(path),
        headers: _jsonHeaders,
        body: body == null ? null : jsonEncode(body),
      ),
    );
    return _read(response);
  }

  Future<void> delete(String path) async {
    final response = await _timed(
      () => http.delete(_uri(path), headers: _authorization),
    );
    if (response.statusCode == 401) {
      throw const MobileApiException(401, '登录已过期，请重新登录');
    }
    if (response.statusCode == 204 || response.statusCode == 200) return;
    throw _failure(response);
  }

  /// Uploads one local file. The name used by the library is the local name of
  /// the file, which is what the web client does as well.
  ///
  /// On Android the bytes leave through a foreground service so the OS does not
  /// freeze or kill the transfer when the user switches apps. Other platforms
  /// keep the Dart multipart request.
  Future<Map<String, dynamic>> upload(
    String path, {
    required String filePath,
    required String filename,
    Map<String, String> fields = const {},
  }) async {
    if (Platform.isAndroid) {
      return _uploadOnAndroid(
        path,
        filePath: filePath,
        filename: filename,
        fields: fields,
      );
    }
    return _uploadInDart(
      path,
      filePath: filePath,
      filename: filename,
      fields: fields,
    );
  }

  Future<Map<String, dynamic>> _uploadOnAndroid(
    String path, {
    required String filePath,
    required String filename,
    required Map<String, String> fields,
  }) async {
    try {
      final outcome = await LocalFiles.uploadInBackground(
        url: _uri(path).toString(),
        token: token,
        filePath: filePath,
        filename: filename,
        directoryId: fields['directoryId'],
      );
      final ok = outcome['ok'] == true;
      final statusCode = outcome['statusCode'] as int?;
      final body = outcome['body'] as String? ?? '';
      final errorMessage = outcome['errorMessage'] as String?;
      if (ok) {
        if (body.isEmpty) return const <String, dynamic>{};
        try {
          return jsonDecode(body) as Map<String, dynamic>;
        } on FormatException {
          throw const MobileApiException(null, '服务器返回了无法识别的数据');
        }
      }
      if (statusCode == 401) {
        throw const MobileApiException(401, '登录已过期，请重新登录');
      }
      throw MobileApiException(
        statusCode,
        errorMessage ?? _messageFor(statusCode ?? 0),
      );
    } on MobileApiException {
      rethrow;
    } on LocalFilesException catch (exception) {
      throw MobileApiException(null, exception.message);
    }
  }

  Future<Map<String, dynamic>> _uploadInDart(
    String path, {
    required String filePath,
    required String filename,
    required Map<String, String> fields,
  }) async {
    try {
      final request = http.MultipartRequest('POST', _uri(path))
        ..headers.addAll(_authorization)
        ..fields.addAll(fields)
        ..files.add(await http.MultipartFile.fromPath('file', filePath,
            filename: filename));
      // send() covers the whole body transfer; do not use the short JSON timeout.
      final streamed = await request.send().timeout(_uploadTimeout);
      final response =
          await http.Response.fromStream(streamed).timeout(_uploadTimeout);
      return _read(response);
    } on MobileApiException {
      rethrow;
    } on TimeoutException {
      throw const MobileApiException(null, '上传超时，请检查网络后重试');
    } on SocketException {
      throw const MobileApiException(null, '无法连接服务器，请稍后重试');
    } on http.ClientException {
      throw const MobileApiException(null, '无法连接服务器，请稍后重试');
    }
  }

  /// Streams the original file to [filePath]. The bytes never go through
  /// memory, so a large video can be downloaded on a phone.
  Future<void> downloadTo(String path, {required String filePath}) async {
    final client = http.Client();
    try {
      final request = http.Request('GET', _uri(path))
        ..headers.addAll(_authorization);
      final streamed = await client.send(request).timeout(_timeout);
      if (streamed.statusCode == 401) {
        throw const MobileApiException(401, '登录已过期，请重新登录');
      }
      if (streamed.statusCode != 200) {
        throw MobileApiException(
          streamed.statusCode,
          _messageFor(streamed.statusCode),
        );
      }
      final file = File(filePath);
      await file.parent.create(recursive: true);
      final sink = file.openWrite();
      try {
        await sink.addStream(streamed.stream);
        await sink.flush();
      } finally {
        await sink.close();
      }
    } on TimeoutException {
      throw const MobileApiException(null, '无法连接服务器，请稍后重试');
    } on SocketException {
      throw const MobileApiException(null, '无法连接服务器，请稍后重试');
    } on http.ClientException {
      throw const MobileApiException(null, '无法连接服务器，请稍后重试');
    } finally {
      client.close();
    }
  }

  Future<http.Response> _timed(Future<http.Response> Function() send) async {
    try {
      return await send().timeout(_timeout);
    } on TimeoutException {
      throw const MobileApiException(null, '无法连接服务器，请稍后重试');
    } on SocketException {
      throw const MobileApiException(null, '无法连接服务器，请稍后重试');
    } on http.ClientException {
      throw const MobileApiException(null, '无法连接服务器，请稍后重试');
    }
  }

  Map<String, dynamic> _read(http.Response response) {
    if (response.statusCode == 401) {
      throw const MobileApiException(401, '登录已过期，请重新登录');
    }
    if (response.statusCode >= 200 && response.statusCode < 300) {
      if (response.body.isEmpty) return const <String, dynamic>{};
      try {
        return jsonDecode(response.body) as Map<String, dynamic>;
      } on FormatException {
        throw const MobileApiException(null, '服务器返回了无法识别的数据');
      }
    }
    throw _failure(response);
  }

  MobileApiException _failure(http.Response response) =>
      MobileApiException(response.statusCode, _messageFor(response.statusCode));

  String _messageFor(int statusCode) => switch (statusCode) {
        401 => '登录已过期，请重新登录',
        403 => '当前账号无权执行此操作',
        404 => '找不到对应的内容',
        409 => '服务器拒绝了这次操作',
        503 => '预览服务暂不可用',
        _ => '请求失败（$statusCode）',
      };
}

class MobileApiException implements Exception {
  const MobileApiException(this.statusCode, this.message);

  final int? statusCode;
  final String message;

  bool get expired => statusCode == 401;

  @override
  String toString() => message;
}
