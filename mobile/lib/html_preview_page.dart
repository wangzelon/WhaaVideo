import 'package:material_ui/material_ui.dart';
import 'package:webview_flutter/webview_flutter.dart';

import 'library_file.dart';
import 'mobile_api.dart';

/// Opens one HTML file in a WebView. The page is loaded from memory, not from
/// the API origin, so its scripts do not receive the login.
class HtmlPreviewPage extends StatefulWidget {
  const HtmlPreviewPage({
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
  State<HtmlPreviewPage> createState() => _HtmlPreviewPageState();
}

class _HtmlPreviewPageState extends State<HtmlPreviewPage> {
  late final MobileApi _api =
      MobileApi(baseUrl: widget.apiBaseUrl, token: widget.token);
  WebViewController? _controller;
  String? _error;

  @override
  void initState() {
    super.initState();
    _load();
  }

  Future<void> _load() async {
    try {
      final content = await _api.text('/files/${widget.file.id}/inline');
      final controller = WebViewController();
      await controller.setJavaScriptMode(JavaScriptMode.unrestricted);
      await controller.setBackgroundColor(Colors.white);
      await controller.setNavigationDelegate(
        NavigationDelegate(
          onNavigationRequest: (request) {
            final uri = Uri.tryParse(request.url);
            if (uri == null) return NavigationDecision.prevent;
            switch (uri.scheme) {
              case 'about':
              case 'data':
              case 'blob':
              case 'http':
              case 'https':
                return NavigationDecision.navigate;
              default:
                return NavigationDecision.prevent;
            }
          },
        ),
      );
      await controller.loadHtmlString(content);
      if (mounted) setState(() => _controller = controller);
    } on MobileApiException catch (exception) {
      if (exception.expired) {
        await widget.onUnauthorized();
        return;
      }
      if (mounted) setState(() => _error = exception.message);
    } catch (_) {
      if (mounted) setState(() => _error = '页面没有加载');
    }
  }

  @override
  Widget build(BuildContext context) => Scaffold(
        appBar: AppBar(title: Text(widget.file.name)),
        body: _error != null
            ? Center(
                child: Padding(
                  padding: const EdgeInsets.all(24),
                  child: Text(_error!, textAlign: TextAlign.center),
                ),
              )
            : _controller == null
                ? const Center(child: CircularProgressIndicator())
                : WebViewWidget(controller: _controller!),
      );
}
