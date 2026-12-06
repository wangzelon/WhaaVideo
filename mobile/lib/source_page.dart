import 'dart:async';

import 'package:material_ui/material_ui.dart';

import 'directory_picker_page.dart';
import 'library_file.dart';
import 'mobile_api.dart';

class SourceItem {
  const SourceItem({
    required this.id,
    required this.name,
    required this.directoryId,
    required this.directoryName,
    required this.sourceText,
    required this.page,
    required this.kind,
    required this.documentFormat,
    required this.cycleMinutes,
    required this.nextRunAt,
    required this.lastStartedAt,
    required this.lastFinishedAt,
    required this.lastImportedCount,
    required this.lastError,
    required this.running,
  });

  final String id;
  final String name;
  final String directoryId;
  final String directoryName;
  final String sourceText;
  final bool page;
  final String kind;
  final String documentFormat;
  final int cycleMinutes;
  final String nextRunAt;
  final String lastStartedAt;
  final String lastFinishedAt;
  final int lastImportedCount;
  final String lastError;
  final bool running;

  factory SourceItem.fromJson(Map<String, dynamic> json) => SourceItem(
        id: json['id'] as String? ?? '',
        name: json['name'] as String? ?? '',
        directoryId: json['directoryId'] as String? ?? '',
        directoryName: json['directoryName'] as String? ?? '',
        sourceText: json['sourceText'] as String? ?? '',
        page: json['page'] as bool? ?? false,
        kind: json['kind'] == 'ARTICLE' ? 'ARTICLE' : 'VIDEO',
        documentFormat: json['documentFormat'] == 'pdf' ? 'pdf' : 'docx',
        cycleMinutes: (json['cycleMinutes'] as num?)?.toInt() ?? 0,
        nextRunAt: json['nextRunAt'] as String? ?? '',
        lastStartedAt: json['lastStartedAt'] as String? ?? '',
        lastFinishedAt: json['lastFinishedAt'] as String? ?? '',
        lastImportedCount: (json['lastImportedCount'] as num?)?.toInt() ?? 0,
        lastError: json['lastError'] as String? ?? '',
        running: json['running'] as bool? ?? false,
      );
}

/// Lists the ingest sources and lets an administrator create, run, edit and
/// delete them. A running source is polled until it finishes so the result of
/// that run, including the addresses that could not be ingested, is visible.
class SourcePage extends StatefulWidget {
  const SourcePage({
    required this.api,
    required this.onUnauthorized,
    super.key,
  });

  final MobileApi api;
  final Future<void> Function() onUnauthorized;

  @override
  State<SourcePage> createState() => _SourcePageState();
}

class _SourcePageState extends State<SourcePage> {
  List<SourceItem> _sources = const <SourceItem>[];
  bool _loading = true;
  String? _error;
  String? _notice;
  String? _busyId;
  Timer? _poll;

  @override
  void initState() {
    super.initState();
    _load();
  }

  @override
  void dispose() {
    _poll?.cancel();
    super.dispose();
  }

  Future<void> _load() async {
    try {
      final data = await widget.api.get('/sources');
      final sources = (data['sources'] as List<dynamic>? ?? [])
          .map((item) => SourceItem.fromJson(item as Map<String, dynamic>))
          .toList();
      if (mounted) {
        setState(() {
          _sources = sources;
          _loading = false;
          _error = null;
        });
        _schedulePolling();
      }
    } on MobileApiException catch (exception) {
      if (exception.expired) {
        await widget.onUnauthorized();
        return;
      }
      if (mounted) {
        setState(() {
          _error = exception.message;
          _loading = false;
        });
      }
    } catch (_) {
      if (mounted) {
        setState(() {
          _error = '无法连接服务器，请稍后重试';
          _loading = false;
        });
      }
    }
  }

  void _schedulePolling() {
    if (!_sources.any((source) => source.running)) {
      _poll?.cancel();
      _poll = null;
      return;
    }
    if (_poll != null) return;
    _poll = Timer.periodic(const Duration(seconds: 4), (_) => _load());
  }

  Future<void> _execute(SourceItem source) async {
    setState(() {
      _busyId = source.id;
      _error = null;
      _notice = null;
    });
    try {
      await widget.api.post('/sources/${source.id}/executions');
      if (mounted) setState(() => _notice = '来源已开始执行');
      await _load();
    } on MobileApiException catch (exception) {
      if (exception.expired) {
        await widget.onUnauthorized();
        return;
      }
      if (mounted) {
        setState(() => _error = exception.statusCode == 409
            ? '这个来源正在执行'
            : '来源没有开始执行');
      }
    } catch (_) {
      if (mounted) setState(() => _error = '无法连接服务器，请稍后重试');
    } finally {
      if (mounted) setState(() => _busyId = null);
    }
  }

  Future<void> _delete(SourceItem source) async {
    final confirmed = await showDialog<bool>(
      context: context,
      builder: (context) => AlertDialog(
        title: Text('删除来源“${source.name}”？'),
        content: const Text('已经入库的文件会留在原来的目录里。'),
        actions: [
          TextButton(
            onPressed: () => Navigator.of(context).pop(false),
            child: const Text('不删'),
          ),
          FilledButton(
            onPressed: () => Navigator.of(context).pop(true),
            child: const Text('删除'),
          ),
        ],
      ),
    );
    if (confirmed != true) return;
    try {
      await widget.api.delete('/sources/${source.id}');
      await _load();
    } on MobileApiException catch (exception) {
      if (exception.expired) {
        await widget.onUnauthorized();
        return;
      }
      if (mounted) setState(() => _error = '来源没有删除');
    } catch (_) {
      if (mounted) setState(() => _error = '无法连接服务器，请稍后重试');
    }
  }

  Future<void> _edit({SourceItem? source}) async {
    final saved = await Navigator.of(context).push<bool>(
      MaterialPageRoute<bool>(
        builder: (_) => SourceEditorPage(
          api: widget.api,
          onUnauthorized: widget.onUnauthorized,
          source: source,
        ),
      ),
    );
    if (saved == true) await _load();
  }

  @override
  Widget build(BuildContext context) => Scaffold(
        appBar: AppBar(
          title: const Text('来源'),
          actions: [
            IconButton(
              tooltip: '刷新',
              onPressed: _load,
              icon: const Icon(Icons.refresh),
            ),
          ],
        ),
        floatingActionButton: FloatingActionButton.extended(
          onPressed: () => _edit(),
          icon: const Icon(Icons.add),
          label: const Text('新建来源'),
        ),
        body: RefreshIndicator(
          onRefresh: _load,
          child: ListView(
            padding: const EdgeInsets.fromLTRB(12, 12, 12, 96),
            children: [
              if (_loading) const LinearProgressIndicator(),
              if (_error != null)
                ListTile(
                  leading: const Icon(Icons.error_outline),
                  title: Text(_error!),
                ),
              if (_notice != null)
                ListTile(
                  leading: const Icon(Icons.info_outline),
                  title: Text(_notice!),
                ),
              if (!_loading && _sources.isEmpty)
                const ListTile(
                  leading: Icon(Icons.inbox_outlined),
                  title: Text('还没有来源'),
                  subtitle: Text('视频来源经 yt-dlp 入库；文章来源把网页总结成 PDF 或 Word。'),
                ),
              for (final source in _sources) _sourceCard(source),
            ],
          ),
        ),
      );

  Widget _sourceCard(SourceItem source) {
    final hours = source.cycleMinutes > 0
        ? (source.cycleMinutes / 60).toStringAsFixed(
            source.cycleMinutes % 60 == 0 ? 0 : 1)
        : null;
    return Card(
      margin: const EdgeInsets.only(bottom: 12),
      child: Padding(
        padding: const EdgeInsets.all(12),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Row(
              children: [
                Expanded(
                  child: Text(source.name,
                      style: Theme.of(context).textTheme.titleMedium),
                ),
                if (source.running)
                  const Chip(
                    avatar: SizedBox(
                      width: 14,
                      height: 14,
                      child: CircularProgressIndicator(strokeWidth: 2),
                    ),
                    label: Text('执行中'),
                  ),
              ],
            ),
            const SizedBox(height: 6),
            Text(source.kind == 'ARTICLE'
                ? (source.documentFormat == 'pdf' ? '文章 · PDF' : '文章 · Word')
                : (source.page ? '视频 · 页面' : '视频 · 直链')),
            Text('目录：${source.directoryName}'),
            Text(hours == null ? '周期：不重复' : '周期：每 $hours 小时'),
            if (source.nextRunAt.isNotEmpty)
              Text('下次执行：${formatInstant(source.nextRunAt)}'),
            if (source.lastFinishedAt.isNotEmpty)
              Text(
                '上次执行：${formatInstant(source.lastFinishedAt)}，入库 ${source.lastImportedCount} 个',
              ),
            if (source.lastError.isNotEmpty)
              Padding(
                padding: const EdgeInsets.only(top: 6),
                child: Text(
                  source.lastError,
                  style: TextStyle(color: Theme.of(context).colorScheme.error),
                ),
              ),
            if (source.sourceText.isNotEmpty)
              Padding(
                padding: const EdgeInsets.only(top: 6),
                child: Text(
                  source.kind == 'ARTICLE'
                      ? '文章地址：${source.sourceText}'
                      : source.page
                          ? '页面地址：${source.sourceText}'
                          : source.sourceText,
                  maxLines: 3,
                  overflow: TextOverflow.ellipsis,
                  style: Theme.of(context).textTheme.bodySmall,
                ),
              ),
            const SizedBox(height: 8),
            Wrap(
              spacing: 8,
              children: [
                FilledButton.tonalIcon(
                  onPressed: source.running || _busyId == source.id
                      ? null
                      : () => _execute(source),
                  icon: const Icon(Icons.play_arrow),
                  label: const Text('执行'),
                ),
                OutlinedButton.icon(
                  onPressed: () => _edit(source: source),
                  icon: const Icon(Icons.edit_outlined),
                  label: const Text('修改'),
                ),
                TextButton.icon(
                  onPressed: () => _delete(source),
                  icon: const Icon(Icons.delete_outline),
                  label: const Text('删除'),
                ),
              ],
            ),
          ],
        ),
      ),
    );
  }
}

/// Creates or changes one source. The directory is chosen from the same tree
/// the rest of the app walks, and the cycle is entered in hours because the
/// server accepts nothing shorter than one hour.
class SourceEditorPage extends StatefulWidget {
  const SourceEditorPage({
    required this.api,
    required this.onUnauthorized,
    this.source,
    super.key,
  });

  final MobileApi api;
  final Future<void> Function() onUnauthorized;
  final SourceItem? source;

  @override
  State<SourceEditorPage> createState() => _SourceEditorPageState();
}

class _SourceEditorPageState extends State<SourceEditorPage> {
  final _name = TextEditingController();
  final _text = TextEditingController();
  final _cycleHours = TextEditingController();
  late DirectoryChoice _directory = const DirectoryChoice.root();
  String _kind = 'VIDEO';
  String _documentFormat = 'docx';
  bool _page = false;
  bool _saving = false;
  String? _error;

  @override
  void initState() {
    super.initState();
    final source = widget.source;
    if (source != null) {
      _name.text = source.name;
      _text.text = source.sourceText;
      _page = source.page;
      _kind = source.kind;
      _documentFormat = source.documentFormat;
      if (source.cycleMinutes > 0) {
        _cycleHours.text = (source.cycleMinutes / 60)
            .toStringAsFixed(source.cycleMinutes % 60 == 0 ? 0 : 1);
      }
      _directory = source.directoryId == 'root' || source.directoryId.isEmpty
          ? const DirectoryChoice.root()
          : DirectoryChoice(
              id: source.directoryId, name: source.directoryName);
    }
  }

  @override
  void dispose() {
    _name.dispose();
    _text.dispose();
    _cycleHours.dispose();
    super.dispose();
  }

  Future<void> _chooseDirectory() async {
    final chosen = await Navigator.of(context).push<DirectoryChoice>(
      MaterialPageRoute<DirectoryChoice>(
        builder: (_) => DirectoryPickerPage(
          api: widget.api,
          onUnauthorized: widget.onUnauthorized,
          title: '选择来源的目标目录',
        ),
      ),
    );
    if (chosen != null && mounted) setState(() => _directory = chosen);
  }

  Future<void> _save() async {
    final name = _name.text.trim();
    final text = _text.text.trim();
    final hours = int.tryParse(_cycleHours.text.trim());
    final article = _kind == 'ARTICLE';
    if (name.isEmpty) {
      setState(() => _error = '请填写来源名称');
      return;
    }
    if (text.isEmpty) {
      setState(() => _error = article ? '请填写文章地址，每行一个' : '请填写页面地址或视频直链');
      return;
    }
    if (_cycleHours.text.trim().isNotEmpty && (hours == null || hours < 1)) {
      setState(() => _error = '周期至少为 1 小时，0 表示不重复');
      return;
    }
    setState(() {
      _saving = true;
      _error = null;
    });
    final body = <String, Object?>{
      'name': name,
      'sourceText': text,
      'page': article ? false : _page,
      'kind': _kind,
      'documentFormat': article ? _documentFormat : null,
      'directoryId': _directory.id,
      'cycleMinutes': hours == null || hours <= 0 ? null : hours * 60,
    };
    try {
      final source = widget.source;
      if (source == null) {
        await widget.api.post('/sources', body: body);
      } else {
        await widget.api.put('/sources/${source.id}', body: body);
      }
      if (mounted) Navigator.of(context).pop(true);
    } on MobileApiException catch (exception) {
      if (exception.expired) {
        await widget.onUnauthorized();
        return;
      }
      if (mounted) {
        setState(() => _error = exception.statusCode == 400
            ? '来源没有保存：地址只能是 http 或 https，文章要选择 PDF 或 Word，周期不得短于 1 小时'
            : '来源没有保存');
      }
    } catch (_) {
      if (mounted) setState(() => _error = '无法连接服务器，请稍后重试');
    } finally {
      if (mounted) setState(() => _saving = false);
    }
  }

  @override
  Widget build(BuildContext context) => Scaffold(
        appBar: AppBar(
          title: Text(widget.source == null ? '新建来源' : '修改来源'),
          actions: [
            TextButton(
              onPressed: _saving ? null : _save,
              child: const Text('保存'),
            ),
          ],
        ),
        body: ListView(
          padding: const EdgeInsets.all(16),
          children: [
            TextField(
              controller: _name,
              decoration: const InputDecoration(
                labelText: '来源名称',
                border: OutlineInputBorder(),
              ),
            ),
            const SizedBox(height: 16),
            DropdownButtonFormField<String>(
              initialValue: _kind,
              decoration: const InputDecoration(
                labelText: '类型',
                border: OutlineInputBorder(),
              ),
              items: const [
                DropdownMenuItem(value: 'VIDEO', child: Text('视频')),
                DropdownMenuItem(value: 'ARTICLE', child: Text('文章')),
              ],
              onChanged: (value) => setState(() => _kind = value ?? 'VIDEO'),
            ),
            const SizedBox(height: 16),
            if (_kind == 'VIDEO')
              SwitchListTile(
                value: _page,
                onChanged: (value) => setState(() => _page = value),
                title: const Text('页面来源'),
                subtitle: Text(_page
                    ? '页内链接；微博/小红书/抖音/快手/B站/爱奇艺/腾讯/优酷公开分享页'
                    : '每行一条视频直链'),
                contentPadding: EdgeInsets.zero,
              )
            else ...[
              DropdownButtonFormField<String>(
                initialValue: _documentFormat,
                decoration: const InputDecoration(
                  labelText: '总结后的文件',
                  border: OutlineInputBorder(),
                ),
                items: const [
                  DropdownMenuItem(value: 'docx', child: Text('Word（docx）')),
                  DropdownMenuItem(value: 'pdf', child: Text('PDF')),
                ],
                onChanged: (value) =>
                    setState(() => _documentFormat = value ?? 'docx'),
              ),
              const SizedBox(height: 8),
              Text(
                '读取网页正文后入库。未配置总结服务时保存全文。同一地址再次执行会跳过，不会替换已经入库的文件。',
                style: Theme.of(context).textTheme.bodySmall,
              ),
            ],
            const SizedBox(height: 8),
            TextField(
              controller: _text,
              minLines: _kind == 'ARTICLE' || !_page ? 4 : 2,
              maxLines: _kind == 'ARTICLE' || !_page ? 8 : 3,
              keyboardType: TextInputType.url,
              decoration: InputDecoration(
                labelText: _kind == 'ARTICLE'
                    ? '文章地址（每行一个）'
                    : _page
                        ? '页面地址'
                        : '视频直链（每行一个）',
                hintText: 'https://',
                border: const OutlineInputBorder(),
              ),
            ),
            const SizedBox(height: 16),
            TextField(
              controller: _cycleHours,
              keyboardType: TextInputType.number,
              decoration: const InputDecoration(
                labelText: '重复执行间隔（小时，留空表示不重复）',
                border: OutlineInputBorder(),
              ),
            ),
            const SizedBox(height: 8),
            ListTile(
              contentPadding: EdgeInsets.zero,
              leading: const Icon(Icons.folder_outlined),
              title: const Text('目标目录'),
              subtitle: Text(_directory.name),
              trailing: const Icon(Icons.chevron_right),
              onTap: _chooseDirectory,
            ),
            if (_error != null)
              Padding(
                padding: const EdgeInsets.only(top: 8),
                child: Text(
                  _error!,
                  style: TextStyle(color: Theme.of(context).colorScheme.error),
                ),
              ),
            const SizedBox(height: 16),
            FilledButton(
              onPressed: _saving ? null : _save,
              child: _saving
                  ? const SizedBox(
                      width: 18,
                      height: 18,
                      child: CircularProgressIndicator(strokeWidth: 2),
                    )
                  : const Text('保存来源'),
            ),
          ],
        ),
      );
}

/// Formats a server instant in the phone's local time. The server sends UTC.
String formatInstant(String value) {
  final parsed = DateTime.tryParse(value);
  if (parsed == null) return value;
  final local = parsed.toLocal();
  String two(int number) => number.toString().padLeft(2, '0');
  return '${local.year}-${two(local.month)}-${two(local.day)} '
      '${two(local.hour)}:${two(local.minute)}';
}
