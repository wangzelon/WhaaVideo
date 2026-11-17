import 'package:material_ui/material_ui.dart';

import 'library_file.dart';
import 'mobile_api.dart';

/// Walks the directory tree and returns the layer the user confirms.
///
/// A source is bound to a directory and a file is moved into one, so both
/// need the same walk. The root layer can be refused when a move cannot target
/// it.
class DirectoryPickerPage extends StatefulWidget {
  const DirectoryPickerPage({
    required this.api,
    required this.onUnauthorized,
    this.title = '选择目录',
    this.excludedIds = const <String>{},
    this.allowRoot = true,
    super.key,
  });

  final MobileApi api;
  final Future<void> Function() onUnauthorized;
  final String title;
  final Set<String> excludedIds;
  final bool allowRoot;

  @override
  State<DirectoryPickerPage> createState() => _DirectoryPickerPageState();
}

class _DirectoryPickerPageState extends State<DirectoryPickerPage> {
  final List<DirectoryChoice> _levels = <DirectoryChoice>[
    const DirectoryChoice.root(),
  ];
  List<LibraryDirectory> _children = const <LibraryDirectory>[];
  bool _loading = true;
  String? _error;

  DirectoryChoice get _current => _levels.last;

  @override
  void initState() {
    super.initState();
    _loadCurrent();
  }

  Future<void> _loadCurrent() async {
    setState(() {
      _loading = true;
      _error = null;
    });
    try {
      final data = _current.isRoot
          ? await widget.api.get('/home')
          : await widget.api.get('/directories/${_current.id}');
      final children = (data['directories'] as List<dynamic>? ?? [])
          .map((item) => LibraryDirectory.fromJson(item as Map<String, dynamic>))
          .toList();
      if (mounted) {
        setState(() {
          _children = children;
          _loading = false;
        });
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

  void _enter(LibraryDirectory directory) {
    setState(() {
      _levels.add(DirectoryChoice(id: directory.id, name: directory.name));
    });
    _loadCurrent();
  }

  void _back() {
    if (_levels.length <= 1) return;
    setState(() => _levels.removeLast());
    _loadCurrent();
  }

  void _confirm() {
    Navigator.of(context).pop(_current);
  }

  @override
  Widget build(BuildContext context) {
    final canConfirm = !_current.isRoot || widget.allowRoot;
    return Scaffold(
      appBar: AppBar(
        title: Text(_current.isRoot ? widget.title : _current.name),
        leading: _levels.length > 1
            ? IconButton(
                tooltip: '上一级',
                icon: const Icon(Icons.arrow_back),
                onPressed: _back,
              )
            : null,
      ),
      body: Column(
        children: [
          ListTile(
            dense: true,
            leading: const Icon(Icons.account_tree_outlined),
            title: Text(_levels.map((level) => level.name).join(' / ')),
          ),
          if (_loading) const LinearProgressIndicator(),
          if (_error != null)
            ListTile(
              leading: const Icon(Icons.error_outline),
              title: Text(_error!),
              trailing: TextButton(onPressed: _loadCurrent, child: const Text('重试')),
            ),
          Expanded(
            child: _children.isEmpty && !_loading
                ? const Center(child: Text('这一层没有下级目录'))
                : ListView.separated(
                    itemCount: _children.length,
                    separatorBuilder: (_, __) => const Divider(height: 1),
                    itemBuilder: (context, index) {
                      final directory = _children[index];
                      final excluded = widget.excludedIds.contains(directory.id);
                      return ListTile(
                        leading: const Icon(Icons.folder_outlined),
                        title: Text(directory.name),
                        subtitle: excluded ? const Text('不能选这一层') : null,
                        trailing: const Icon(Icons.chevron_right),
                        enabled: !excluded,
                        onTap: excluded ? null : () => _enter(directory),
                      );
                    },
                  ),
          ),
        ],
      ),
      bottomNavigationBar: SafeArea(
        child: Padding(
          padding: const EdgeInsets.all(16),
          child: FilledButton(
            onPressed: canConfirm ? _confirm : null,
            child: Text(_current.isRoot ? '选根目录' : '选“${_current.name}”'),
          ),
        ),
      ),
    );
  }
}
