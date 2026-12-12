import 'package:material_ui/material_ui.dart';

import 'file_card.dart';
import 'file_open.dart';
import 'library_file.dart';
import 'mobile_api.dart';

/// Latest-files home feed: dual-column cards, pull-to-refresh, load-more, and
/// an embedded global search that reuses the same card layout.
class HomePage extends StatefulWidget {
  const HomePage({
    required this.api,
    required this.apiBaseUrl,
    required this.token,
    required this.onUnauthorized,
    super.key,
  });

  final MobileApi api;
  final String apiBaseUrl;
  final String token;
  final Future<void> Function() onUnauthorized;

  @override
  State<HomePage> createState() => _HomePageState();
}

class _HomePageState extends State<HomePage> {
  static const _pageSize = 20;

  final _query = TextEditingController();
  final _scroll = ScrollController();
  final List<LibraryFile> _files = <LibraryFile>[];

  String? _error;
  bool _loading = false;
  bool _loadingMore = false;
  bool _searching = false;
  int _page = 0;
  int _total = 0;
  bool _hasMore = true;

  @override
  void initState() {
    super.initState();
    _scroll.addListener(_onScroll);
    _load(reset: true);
  }

  @override
  void dispose() {
    _scroll.removeListener(_onScroll);
    _scroll.dispose();
    _query.dispose();
    super.dispose();
  }

  void _onScroll() {
    if (!_hasMore || _loading || _loadingMore) return;
    if (_scroll.position.pixels >= _scroll.position.maxScrollExtent - 240) {
      if (_searching) {
        _search(reset: false);
      } else {
        _load(reset: false);
      }
    }
  }

  Future<void> _load({required bool reset}) async {
    if (reset) {
      if (_loading) return;
      setState(() {
        _loading = true;
        _error = null;
        _searching = false;
        _page = 0;
        _hasMore = true;
      });
    } else {
      if (_loadingMore || !_hasMore) return;
      setState(() => _loadingMore = true);
    }

    final page = reset ? 0 : _page + 1;
    try {
      final data = await widget.api.get('/files', queryParameters: {
        'page': '$page',
        'size': '$_pageSize',
      });
      final batch = (data['files'] as List<dynamic>? ?? [])
          .map((value) => LibraryFile.fromJson(value as Map<String, dynamic>))
          .toList();
      final total = (data['total'] as num?)?.toInt() ?? 0;
      if (!mounted) return;
      setState(() {
        if (reset) {
          _files
            ..clear()
            ..addAll(batch);
        } else {
          _files.addAll(batch);
        }
        _page = page;
        _total = total;
        _hasMore = _files.length < _total && batch.isNotEmpty;
        _error = null;
      });
    } on MobileApiException catch (exception) {
      if (exception.expired) {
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

  Future<void> _search({required bool reset}) async {
    final query = _query.text.trim();
    if (query.isEmpty) {
      await _load(reset: true);
      return;
    }
    if (reset) {
      if (_loading) return;
      setState(() {
        _loading = true;
        _error = null;
        _searching = true;
        _page = 0;
        _hasMore = true;
      });
    } else {
      if (_loadingMore || !_hasMore) return;
      setState(() => _loadingMore = true);
    }
    final page = reset ? 0 : _page + 1;
    try {
      final result = await widget.api.get('/search', queryParameters: {
        'text': query,
        'page': '$page',
        'size': '$_pageSize',
      });
      final batch = (result['files'] as List<dynamic>? ?? [])
          .map((value) => LibraryFile.fromJson(value as Map<String, dynamic>))
          .toList();
      final total = (result['total'] as num?)?.toInt() ?? batch.length;
      if (!mounted) return;
      setState(() {
        if (reset) {
          _files
            ..clear()
            ..addAll(batch);
        } else {
          _files.addAll(batch);
        }
        _page = page;
        _total = total;
        _hasMore = _files.length < _total && batch.isNotEmpty;
        _error = null;
      });
    } on MobileApiException catch (exception) {
      if (exception.expired) {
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
        appBar: AppBar(title: const Text('首页')),
        body: Column(
          children: [
            Padding(
              padding: const EdgeInsets.fromLTRB(16, 8, 16, 8),
              child: Row(
                children: [
                  Expanded(
                    child: TextField(
                      controller: _query,
                      textInputAction: TextInputAction.search,
                      onSubmitted: (_) => _search(reset: true),
                      decoration: const InputDecoration(
                        hintText: '搜索文件名或标签',
                        prefixIcon: Icon(Icons.search),
                        border: OutlineInputBorder(),
                        isDense: true,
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
            if (_loading && _files.isEmpty) const LinearProgressIndicator(),
            if (_error != null)
              ListTile(
                leading: const Icon(Icons.error_outline),
                title: Text(_error!),
                trailing: TextButton(
                  onPressed: () =>
                      _searching ? _search(reset: true) : _load(reset: true),
                  child: const Text('重试'),
                ),
              ),
            Expanded(
              child: RefreshIndicator(
                onRefresh: () async {
                  _query.clear();
                  await _load(reset: true);
                },
                child: _files.isEmpty && !_loading
                    ? ListView(
                        physics: const AlwaysScrollableScrollPhysics(),
                        children: [
                          SizedBox(
                            height: MediaQuery.sizeOf(context).height * 0.35,
                            child: Center(
                              child: Text(_searching ? '没有匹配的文件' : '还没有文件'),
                            ),
                          ),
                        ],
                      )
                    : ListView(
                        controller: _scroll,
                        physics: const AlwaysScrollableScrollPhysics(),
                        padding: const EdgeInsets.fromLTRB(12, 0, 12, 24),
                        children: [
                          FileWaterfall(
                            files: _files,
                            apiBaseUrl: widget.apiBaseUrl,
                            token: widget.token,
                            onOpen: _open,
                          ),
                          if (_loadingMore)
                            const Padding(
                              padding: EdgeInsets.symmetric(vertical: 16),
                              child: Center(
                                child: SizedBox(
                                  width: 24,
                                  height: 24,
                                  child:
                                      CircularProgressIndicator(strokeWidth: 2),
                                ),
                              ),
                            ),
                          if (!_hasMore && _files.isNotEmpty && !_loadingMore)
                            const Padding(
                              padding: EdgeInsets.symmetric(vertical: 12),
                              child: Center(child: Text('已经到底了')),
                            ),
                        ],
                      ),
              ),
            ),
          ],
        ),
      );
}
