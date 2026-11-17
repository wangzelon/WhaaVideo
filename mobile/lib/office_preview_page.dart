import 'dart:convert';

import 'package:material_ui/material_ui.dart';
import 'package:webview_flutter/webview_flutter.dart';

import 'library_file.dart';
import 'mobile_api.dart';

class OfficePreviewPage extends StatefulWidget {
  const OfficePreviewPage({
    required this.apiBaseUrl,
    required this.token,
    required this.file,
    required this.onUnauthorized,
    super.key,
  });

  final String apiBaseUrl;
  final String token;
  final LibraryFile file;
  final Future<void> Function() onUnauthorized;

  @override
  State<OfficePreviewPage> createState() => _OfficePreviewPageState();
}

class _OfficePreviewPageState extends State<OfficePreviewPage> {
  late final MobileApi _api =
      MobileApi(baseUrl: widget.apiBaseUrl, token: widget.token);
  WebViewController? _controller;
  String? _error;
  bool _loading = true;

  @override
  void initState() {
    super.initState();
    _loadPreview();
  }

  Future<void> _loadPreview() async {
    try {
      final response = await _api.get('/files/${widget.file.id}/preview');
      final scriptUrl = response['apiScriptUrl'] as String;
      final config = response['config'] as Map<String, dynamic>;
      final scriptUri = Uri.parse(scriptUrl);
      if (!{'http', 'https'}.contains(scriptUri.scheme) ||
          scriptUri.host.isEmpty) {
        throw const MobileApiException(null, '预览服务地址无效');
      }

      final controller = WebViewController();
      await controller.setJavaScriptMode(JavaScriptMode.unrestricted);
      await controller.setBackgroundColor(Colors.white);
      await controller.setNavigationDelegate(
        NavigationDelegate(
          onProgress: (progress) {
            if (mounted && progress >= 100) {
              setState(() => _loading = false);
            }
          },
          onWebResourceError: (error) {
            if (error.isForMainFrame == true && mounted) {
              setState(() {
                _loading = false;
                _error = '预览服务暂不可用';
              });
            }
          },
        ),
      );
      await controller.loadHtmlString(
        _editorHtml(scriptUrl, config),
        baseUrl: scriptUri.origin,
      );
      if (mounted) {
        setState(() {
          _controller = controller;
          _loading = false;
        });
      }
    } on MobileApiException catch (exception) {
      if (exception.statusCode == 401) {
        await widget.onUnauthorized();
        return;
      }
      if (mounted) {
        setState(() {
          _loading = false;
          _error = exception.message;
        });
      }
    } catch (_) {
      if (mounted) {
        setState(() {
          _loading = false;
          _error = '预览服务暂不可用';
        });
      }
    }
  }

  String _editorHtml(String scriptUrl, Map<String, dynamic> config) {
    final script = const HtmlEscape().convert(scriptUrl);
    final configJson = jsonEncode(config).replaceAll('<', r'\u003C');
    return '''
<!doctype html>
<html lang="zh">
<head>
  <meta name="viewport" content="width=device-width, initial-scale=1, maximum-scale=1">
  <meta charset="utf-8">
  <style>html,body,#editor{width:100%;height:100%;margin:0;overflow:hidden}</style>
</head>
<body>
  <div id="editor"></div>
  <script src="$script"></script>
  <script>
    if (window.DocsAPI) {
      new DocsAPI.DocEditor('editor', $configJson);
    } else {
      document.body.innerText = '预览服务暂不可用';
    }
  </script>
</body>
</html>
''';
  }

  @override
  Widget build(BuildContext context) => Scaffold(
        appBar: AppBar(title: Text(widget.file.name)),
        body: Stack(
          children: [
            if (_controller != null) WebViewWidget(controller: _controller!),
            if (_loading) const Center(child: CircularProgressIndicator()),
            if (_error != null)
              Center(
                child: Padding(
                  padding: const EdgeInsets.all(24),
                  child: Column(
                    mainAxisSize: MainAxisSize.min,
                    children: [
                      const Icon(Icons.error_outline, size: 40),
                      const SizedBox(height: 12),
                      Text(_error!, textAlign: TextAlign.center),
                      const SizedBox(height: 12),
                      OutlinedButton(
                        onPressed: () {
                          setState(() {
                            _error = null;
                            _loading = true;
                          });
                          _loadPreview();
                        },
                        child: const Text('重试'),
                      ),
                    ],
                  ),
                ),
              ),
          ],
        ),
      );
}
