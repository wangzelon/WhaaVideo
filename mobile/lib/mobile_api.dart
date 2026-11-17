import 'dart:convert';

import 'package:http/http.dart' as http;

class MobileApi {
  const MobileApi({required this.baseUrl, required this.token});

  final String baseUrl;
  final String token;

  Future<Map<String, dynamic>> get(
    String path, {
    Map<String, String>? queryParameters,
  }) async {
    final root = baseUrl.replaceFirst(RegExp(r'/+$'), '');
    final uri =
        Uri.parse('$root$path').replace(queryParameters: queryParameters);
    final response = await http.get(uri, headers: {
      'Authorization': 'Bearer $token',
    });
    if (response.statusCode == 401) {
      throw const MobileApiException(401, '登录已过期，请重新登录');
    }
    if (response.statusCode != 200) {
      throw MobileApiException(
        response.statusCode,
        _messageFor(response.statusCode),
      );
    }
    try {
      return jsonDecode(response.body) as Map<String, dynamic>;
    } on FormatException {
      throw const MobileApiException(null, '服务器返回了无法识别的数据');
    }
  }

  String _messageFor(int statusCode) => switch (statusCode) {
        403 => '当前账号无权执行此操作',
        404 => '文件不存在或已被删除',
        503 => '预览服务暂不可用',
        _ => '请求失败（$statusCode）',
      };
}

class MobileApiException implements Exception {
  const MobileApiException(this.statusCode, this.message);

  final int? statusCode;
  final String message;

  @override
  String toString() => message;
}
