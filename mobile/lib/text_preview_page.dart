import 'package:material_ui/material_ui.dart';

import 'library_file.dart';
import 'mobile_api.dart';

/// Shows a plain text file as it was uploaded. ONLYOFFICE can open txt too, but
/// it asks which encoding to use every time, so the phone just shows the text.
class TextPreviewPage extends StatefulWidget {
  const TextPreviewPage({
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
  State<TextPreviewPage> createState() => _TextPreviewPageState();
}

class _TextPreviewPageState extends State<TextPreviewPage> {
  late final MobileApi _api =
      MobileApi(baseUrl: widget.apiBaseUrl, token: widget.token);
  String? _content;
  String? _error;

  @override
  void initState() {
    super.initState();
    _load();
  }

  Future<void> _load() async {
    try {
      final content = await _api.text('/files/${widget.file.id}/inline');
      if (mounted) setState(() => _content = content);
    } on MobileApiException catch (exception) {
      if (exception.expired) {
        await widget.onUnauthorized();
        return;
      }
      if (mounted) setState(() => _error = exception.message);
    } catch (_) {
      if (mounted) setState(() => _error = '文本没有加载');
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
            : _content == null
                ? const Center(child: CircularProgressIndicator())
                : SingleChildScrollView(
                    padding: const EdgeInsets.all(16),
                    child: SelectableText(
                      _content!,
                      style: const TextStyle(
                        fontFamily: 'monospace',
                        fontSize: 14,
                        height: 1.55,
                      ),
                    ),
                  ),
      );
}
