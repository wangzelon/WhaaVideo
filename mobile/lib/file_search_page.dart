import 'package:material_ui/material_ui.dart';

import 'image_preview_page.dart';
import 'library_file.dart';
import 'mobile_api.dart';
import 'office_preview_page.dart';
import 'text_preview_page.dart';
import 'video_playback_page.dart';

class FileSearchPage extends StatefulWidget {
  const FileSearchPage({
    required this.apiBaseUrl,
    required this.token,
    required this.onUnauthorized,
    super.key,
  });

  final String apiBaseUrl;
  final String token;
  final Future<void> Function() onUnauthorized;

  @override
  State<FileSearchPage> createState() => _FileSearchPageState();
}

class _FileSearchPageState extends State<FileSearchPage> {
  final _query = TextEditingController();
  late final MobileApi _api =
      MobileApi(baseUrl: widget.apiBaseUrl, token: widget.token);
  List<LibraryFile>? _files;
  String? _error;
  bool _loading = false;

  @override
  void dispose() {
    _query.dispose();
    super.dispose();
  }

  Future<void> _search() async {
    final query = _query.text.trim();
    if (query.isEmpty) {
      setState(() {
        _files = null;
        _error = null;
      });
      return;
    }
    setState(() {
      _loading = true;
      _error = null;
    });
    try {
      final result =
          await _api.get('/search', queryParameters: {'text': query});
      final files = (result['files'] as List<dynamic>? ?? [])
          .map((file) => LibraryFile.fromJson(file as Map<String, dynamic>))
          .toList();
      if (mounted) setState(() => _files = files);
    } on MobileApiException catch (exception) {
      if (exception.statusCode == 401) {
        await widget.onUnauthorized();
        return;
      }
      if (mounted) setState(() => _error = exception.message);
    } catch (_) {
      if (mounted) setState(() => _error = '无法连接服务器，请稍后重试');
    } finally {
      if (mounted) setState(() => _loading = false);
    }
  }

  Future<void> _openPreview(LibraryFile file) async {
    final page = file.image
        ? ImagePreviewPage(
            apiBaseUrl: widget.apiBaseUrl,
            token: widget.token,
            file: file,
          )
        : file.text
            ? TextPreviewPage(
                apiBaseUrl: widget.apiBaseUrl,
                token: widget.token,
                file: file,
                onUnauthorized: widget.onUnauthorized,
              )
            : OfficePreviewPage(
                apiBaseUrl: widget.apiBaseUrl,
                token: widget.token,
                file: file,
                onUnauthorized: widget.onUnauthorized,
              );
    await Navigator.of(context).push<void>(
      MaterialPageRoute<void>(builder: (_) => page),
    );
  }

  Future<void> _playVideo(LibraryFile file) async {
    await Navigator.of(context).push(MaterialPageRoute<void>(
      builder: (_) => VideoPlaybackPage(
        apiBaseUrl: widget.apiBaseUrl,
        token: widget.token,
        file: file,
        onUnauthorized: widget.onUnauthorized,
      ),
    ));
  }

  @override
  Widget build(BuildContext context) => Scaffold(
        appBar: AppBar(title: const Text('搜索文件')),
        body: Column(
          children: [
            Padding(
              padding: const EdgeInsets.fromLTRB(16, 12, 16, 8),
              child: Row(
                children: [
                  Expanded(
                    child: TextField(
                      controller: _query,
                      autofocus: true,
                      textInputAction: TextInputAction.search,
                      onSubmitted: (_) => _search(),
                      decoration: const InputDecoration(
                        labelText: '文件名或标签',
                        hintText: '输入文字搜索整棵目录树',
                        prefixIcon: Icon(Icons.search),
                        border: OutlineInputBorder(),
                      ),
                    ),
                  ),
                  const SizedBox(width: 8),
                  FilledButton(
                    onPressed: _loading ? null : _search,
                    child: const Text('搜索'),
                  ),
                ],
              ),
            ),
            if (_loading) const LinearProgressIndicator(),
            if (_error != null)
              ListTile(
                leading: const Icon(Icons.error_outline),
                title: Text(_error!),
              ),
            Expanded(child: _results()),
          ],
        ),
      );

  Widget _results() {
    final files = _files;
    if (files == null) {
      return const Center(child: Text('输入文件名或标签后搜索'));
    }
    if (files.isEmpty) {
      return const Center(child: Text('没有匹配的文件'));
    }
    return ListView.separated(
      padding: const EdgeInsets.all(12),
      itemCount: files.length,
      separatorBuilder: (_, __) => const Divider(height: 1),
      itemBuilder: (context, index) => _fileTile(files[index]),
    );
  }

  Widget _fileTile(LibraryFile file) {
    final actions = <Widget>[
      if (file.previewable || file.image || file.text)
        IconButton(
          tooltip: '预览',
          onPressed: () => _openPreview(file),
          icon: const Icon(Icons.visibility_outlined),
        ),
      if (file.watchable)
        IconButton(
          tooltip: '播放',
          onPressed: () => _playVideo(file),
          icon: const Icon(Icons.play_circle_outline),
        ),
    ];
    final status = switch (file.videoStatus) {
      'PENDING' => '转码中',
      'FAILED' => '转码失败',
      _ => null,
    };
    final details = [
      if (file.tags.isNotEmpty) file.tags.join(' · '),
      if (status != null) status,
    ];
    return ListTile(
      leading: Icon(file.watchable
          ? Icons.video_file_outlined
          : Icons.insert_drive_file_outlined),
      title: Text(file.name, maxLines: 2, overflow: TextOverflow.ellipsis),
      subtitle: details.isEmpty ? null : Text(details.join('  |  ')),
      trailing: actions.isEmpty ? null : Wrap(children: actions),
    );
  }
}
