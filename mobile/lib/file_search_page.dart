import 'package:material_ui/material_ui.dart';

import 'file_open.dart';
import 'library_file.dart';
import 'mobile_api.dart';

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
  static const _pageSize = 50;

  final _query = TextEditingController();
  late final MobileApi _api =
      MobileApi(baseUrl: widget.apiBaseUrl, token: widget.token);
  List<LibraryFile>? _files;
  String? _error;
  bool _loading = false;
  bool _loadingMore = false;
  int _page = 0;
  int _total = 0;

  @override
  void dispose() {
    _query.dispose();
    super.dispose();
  }

  Future<void> _search({required bool reset}) async {
    final query = _query.text.trim();
    if (query.isEmpty) {
      setState(() {
        _files = null;
        _error = null;
        _total = 0;
        _page = 0;
      });
      return;
    }
    if (reset) {
      setState(() {
        _loading = true;
        _error = null;
      });
    } else {
      if (_loadingMore || _files == null || _files!.length >= _total) return;
      setState(() => _loadingMore = true);
    }
    final page = reset ? 0 : _page + 1;
    try {
      final result = await _api.get('/search', queryParameters: {
        'text': query,
        'page': '$page',
        'size': '$_pageSize',
      });
      final batch = (result['files'] as List<dynamic>? ?? [])
          .map((file) => LibraryFile.fromJson(file as Map<String, dynamic>))
          .toList();
      final total = (result['total'] as num?)?.toInt() ?? batch.length;
      if (!mounted) return;
      setState(() {
        _files = reset ? batch : <LibraryFile>[..._files ?? [], ...batch];
        _page = page;
        _total = total;
      });
    } on MobileApiException catch (exception) {
      if (exception.statusCode == 401) {
        await widget.onUnauthorized();
        return;
      }
      if (mounted) setState(() => _error = exception.message);
    } catch (_) {
      if (mounted) setState(() => _error = '无法连接服务器，请稍后重试');
    } finally {
      if (mounted) {
        setState(() {
          _loading = false;
          _loadingMore = false;
        });
      }
    }
  }

  Future<void> _open(LibraryFile file) => openLibraryFile(
        context,
        file: file,
        apiBaseUrl: widget.apiBaseUrl,
        token: widget.token,
        onUnauthorized: widget.onUnauthorized,
      );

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
                      onSubmitted: (_) => _search(reset: true),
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
                    onPressed: _loading ? null : () => _search(reset: true),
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
    final hasMore = files.length < _total;
    return ListView.separated(
      padding: const EdgeInsets.all(12),
      itemCount: files.length + (hasMore ? 1 : 0),
      separatorBuilder: (_, __) => const Divider(height: 1),
      itemBuilder: (context, index) {
        if (index == files.length) {
          return ListTile(
            title: Text(_loadingMore ? '加载中…' : '加载更多'),
            onTap: _loadingMore ? null : () => _search(reset: false),
          );
        }
        return _fileTile(files[index]);
      },
    );
  }

  Widget _fileTile(LibraryFile file) {
    final actions = <Widget>[
      if (file.canPreview)
        IconButton(
          tooltip: '预览',
          onPressed: () => _open(file),
          icon: const Icon(Icons.visibility_outlined),
        ),
      if (file.watchable)
        IconButton(
          tooltip: '播放',
          onPressed: () => _open(file),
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
