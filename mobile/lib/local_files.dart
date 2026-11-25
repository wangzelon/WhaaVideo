import 'package:flutter/services.dart';

/// A file the user picked from the phone. The platform side copies the picked
/// content into the app cache and hands back a readable path, so the client can
/// stream it to the server without loading it into memory.
class PickedLocalFile {
  const PickedLocalFile({required this.name, required this.path});

  final String name;
  final String path;
}

/// The bridge to the platform file picker and download folder.
///
/// Android picks through the system document picker and saves into Downloads.
/// iOS picks through the document picker and saves into the app's Documents
/// folder, which the Files app shows.
class LocalFiles {
  static const MethodChannel _channel = MethodChannel('whaa/mobile_files');

  /// Returns null when the user closes the picker without choosing a file.
  static Future<PickedLocalFile?> pick() async {
    final result = await _invokeMap('pick');
    if (result == null) return null;
    final name = result['name'] as String?;
    final path = result['path'] as String?;
    if (name == null || path == null || name.isEmpty) return null;
    return PickedLocalFile(name: name, path: path);
  }

  /// A writable path in the app's cache for a download in progress.
  static Future<String> temporaryPath(String name) async {
    try {
      final path = await _channel
          .invokeMethod<String>('temporaryPath', <String, Object>{'name': name});
      if (path == null || path.isEmpty) {
        throw const LocalFilesException('无法准备下载位置');
      }
      return path;
    } on MissingPluginException {
      throw const LocalFilesException('这台设备暂不支持保存文件');
    } on PlatformException catch (error) {
      throw LocalFilesException(error.message ?? '无法准备下载位置');
    }
  }

  /// Copies a downloaded file where the user can reach it and returns a short
  /// description of that place.
  static Future<String> save({required String path, required String name}) async {
    final result = await _invokeMap('save', <String, Object>{
      'path': path,
      'name': name,
    });
    final location = result?['location'] as String?;
    return location == null || location.isEmpty ? '已保存' : location;
  }

  /// Removes a temporary file that is no longer needed.
  static Future<void> discard(String? path) async {
    if (path == null || path.isEmpty) return;
    try {
      await _channel
          .invokeMethod<void>('discard', <String, Object>{'path': path});
    } on MissingPluginException {
      return;
    } on PlatformException {
      return;
    }
  }

  /// Uploads on Android through a foreground service so the transfer keeps
  /// running after the user leaves the app. Returns the raw platform map with
  /// ok / statusCode / body / errorMessage.
  static Future<Map<String, dynamic>> uploadInBackground({
    required String url,
    required String token,
    required String filePath,
    required String filename,
    String? directoryId,
  }) async {
    try {
      final result = await _channel.invokeMapMethod<String, dynamic>(
        'uploadInBackground',
        <String, Object?>{
          'url': url,
          'token': token,
          'filePath': filePath,
          'filename': filename,
          if (directoryId != null && directoryId.isNotEmpty)
            'directoryId': directoryId,
        },
      );
      if (result == null) {
        throw const LocalFilesException('上传没有完成');
      }
      return Map<String, dynamic>.from(result);
    } on MissingPluginException {
      throw const LocalFilesException('这台设备暂不支持后台上传');
    } on PlatformException catch (error) {
      throw LocalFilesException(error.message ?? '上传没有完成');
    }
  }

  static Future<Map<String, dynamic>?> _invokeMap(
    String method, [
    Map<String, Object>? arguments,
  ]) async {
    try {
      return await _channel.invokeMapMethod<String, dynamic>(method, arguments);
    } on MissingPluginException {
      throw const LocalFilesException('这台设备暂不支持选择或保存文件');
    } on PlatformException catch (error) {
      throw LocalFilesException(error.message ?? '文件操作没有完成');
    }
  }
}

class LocalFilesException implements Exception {
  const LocalFilesException(this.message);

  final String message;

  @override
  String toString() => message;
}
