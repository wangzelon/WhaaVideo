import 'package:material_ui/material_ui.dart';

import 'directory_picker_page.dart';
import 'file_open.dart';
import 'library_file.dart';
import 'local_files.dart';
import 'mobile_api.dart';

/// Library browser: root shows first-level directories only; inside a directory
/// shows that level's child directories and files.
class LibraryPage extends StatefulWidget {
  const LibraryPage({
    required this.api,
    required this.apiBaseUrl,
    required this.token,
    required this.administrator,
    required this.onUnauthorized,
    super.key,
  });

  final MobileApi api;
  final String apiBaseUrl;
  final String token;
  final bool administrator;
  final Future<void> Function() onUnauthorized;

  @override
  State<LibraryPage> createState() => LibraryPageState();
}

class LibraryPageState extends State<LibraryPage> {
  final List<_Level> _stack = <_Level>[];
  String? _error;
  bool _loading = false;
  bool _loadingMore = false;
  bool _working = false;
  bool _bootFailed = false;

  _Level? get _level => _stack.isEmpty ? null : _stack.last;

  String? get currentDirectoryId => _level?.directoryId;

  @override
  void initState() {
    super.initState();
    refresh();
  }

  Future<void> refresh() async {
    final level = _level;
    if (level == null || level.directoryId == null) {
      await _loadRoot();
      return;
    }
    final data = await _run(
      () => widget.api.get('/directories/${level.directoryId}'),
      failure: '这一层没有刷新',
    );
    if (data == null) return;
    if (mounted) {
      setState(() => _stack[_stack.length - 1] = _Level.fromJson(
            data,
            title: level.title,
            directoryId: level.directoryId,
          ));
    }
  }

  Future<void> _loadRoot() async {
    setState(() {
      _loading = true;
      _error = null;
      _bootFailed = false;
    });
    final data = await _run(
      () => widget.api.get('/directories/root'),
      failure: '资源库没有加载',
    );
    if (!mounted) return;
    if (data == null) {
      setState(() {
        _loading = false;
        _bootFailed = _stack.isEmpty;
      });
      return;
    }
    setState(() {
      _stack
        ..clear()
        ..add(_Level.fromJson(data, title: '资源库'));
      _loading = false;
      _bootFailed = false;
    });
  }

  Future<void> _loadMoreFiles() async {
    final level = _level;
    if (level == null ||
        level.directoryId == null ||
        _loadingMore ||
        level.files.length >= level.fileTotal) {
      return;
    }
    setState(() => _loadingMore = true);
    final data = await _run(
      () => widget.api.get(
        '/directories/${level.directoryId}',
        queryParameters: <String, String>{
          'page': '${level.filePage + 1}',
          'size': '${level.fileSize}',
        },
      ),
      failure: '这一层没有加载完',
    );
    if (!mounted) return;
    if (data != null && _level?.directoryId == level.directoryId) {
      final more = _Level.fromJson(
        data,
        title: level.title,
        directoryId: level.directoryId,
      );
      setState(() {
        _stack[_stack.length - 1] = level.appendFiles(more);
        _loadingMore = false;
      });
      return;
    }
    setState(() => _loadingMore = false);
  }

  Future<void> _open(LibraryDirectory directory) async {
    setState(() {
      _loading = true;
      _error = null;
    });
    final data = await _run(
      () => widget.api.get('/directories/${directory.id}'),
      failure: '目录没有打开',
    );
    if (data != null && mounted) {
      setState(() => _stack.add(_Level.fromJson(
            data,
            title: directory.name,
            directoryId: directory.id,
          )));
    }
    if (mounted) setState(() => _loading = false);
  }

  Future<Map<String, dynamic>?> _run(
    Future<Map<String, dynamic>> Function() action, {
    String? failure,
    String? conflict,
  }) async {
    try {
      return await action();
    } on MobileApiException catch (exception) {
      if (exception.expired) {
        await widget.onUnauthorized();
        return null;
      }
      if (mounted) {
        setState(() => _error = exception.statusCode == 409 && conflict != null
            ? conflict
            : failure ?? exception.message);
      }
      return null;
    } on LocalFilesException catch (exception) {
      if (mounted) setState(() => _error = exception.message);
      return null;
    } catch (_) {
      if (mounted) setState(() => _error = '无法连接服务器，请稍后重试');
      return null;
    }
  }

  Future<bool> _runAction(
    Future<void> Function() action, {
    String? failure,
    String? conflict,
  }) async {
    try {
      await action();
      return true;
    } on MobileApiException catch (exception) {
      if (exception.expired) {
        await widget.onUnauthorized();
        return false;
      }
      if (mounted) {
        setState(() => _error = exception.statusCode == 409 && conflict != null
            ? conflict
            : failure ?? exception.message);
      }
      return false;
    } catch (_) {
      if (mounted) setState(() => _error = '无法连接服务器，请稍后重试');
      return false;
    }
  }

  Future<void> uploadToCurrentDirectory() async {
    PickedLocalFile? picked;
    try {
      picked = await LocalFiles.pick();
    } on LocalFilesException catch (exception) {
      if (mounted) setState(() => _error = exception.message);
      return;
    }
    if (picked == null) return;
    setState(() {
      _working = true;
      _error = null;
    });
    _notice('“${picked.name}”正在后台上传，可切换到其他应用');
    try {
      final directoryId = currentDirectoryId;
      await widget.api.upload(
        '/files',
        filePath: picked.path,
        filename: picked.name,
        fields: {
          if (directoryId != null) 'directoryId': directoryId,
        },
      );
      _notice('“${picked.name}”已入库');
      await refresh();
    } on MobileApiException catch (exception) {
      if (exception.expired) {
        await widget.onUnauthorized();
      } else if (mounted) {
        setState(() => _error = exception.message);
      }
    } catch (_) {
      if (mounted) setState(() => _error = '无法连接服务器，请稍后重试');
    } finally {
      await LocalFiles.discard(picked.path);
      if (mounted) setState(() => _working = false);
    }
  }

  Future<void> _createDirectory() async {
    final name = await _askText(title: '新建目录', label: '目录名称');
    if (name == null || name.trim().isEmpty) return;
    final level = _level;
    await _run(
      () => widget.api.post('/directories', body: {
        'name': name.trim(),
        if (level?.directoryId != null) 'parentId': level!.directoryId!,
      }),
      failure: '目录没有建成',
      conflict: '同一层已经有这个目录',
    );
    await refresh();
  }

  Future<void> _renameLevel() async {
    final level = _level;
    if (level?.directoryId == null) return;
    final name = await _askText(
      title: '重命名目录',
      label: '新名称',
      initial: level!.title,
    );
    if (name == null || name.trim().isEmpty) return;
    await _run(
      () => widget.api.patch('/directories/${level.directoryId}',
          body: {'name': name.trim()}),
      failure: '目录没有改名',
      conflict: '同一层已经有这个目录',
    );
    await refresh();
  }

  Future<void> _deleteLevel() async {
    final level = _level;
    if (level?.directoryId == null) return;
    final confirmed = await _confirm(
      title: '删除目录“${level!.title}”？',
      message: '其中的下级目录和文件会一起删除。',
    );
    if (!confirmed) return;
    setState(() {
      _working = true;
      _error = null;
    });
    try {
      await widget.api.delete('/directories/${level.directoryId}');
      await _leaveLevel();
    } on MobileApiException catch (exception) {
      if (exception.expired) {
        await widget.onUnauthorized();
      } else if (mounted) {
        setState(() => _error = exception.statusCode == 409
            ? '这个目录被来源指向，不能删除'
            : '目录没有删除');
      }
    } catch (_) {
      if (mounted) setState(() => _error = '无法连接服务器，请稍后重试');
    } finally {
      if (mounted) setState(() => _working = false);
    }
  }

  Future<void> _leaveLevel() async {
    if (_stack.length > 1) {
      setState(() => _stack.removeLast());
      await refresh();
      return;
    }
    await _loadRoot();
  }

  Future<void> _renameDirectory(LibraryDirectory directory) async {
    final name = await _askText(
      title: '重命名目录',
      label: '新名称',
      initial: directory.name,
    );
    if (name == null || name.trim().isEmpty) return;
    await _run(
      () => widget.api.patch('/directories/${directory.id}',
          body: {'name': name.trim()}),
      failure: '目录没有改名',
      conflict: '同一层已经有这个目录',
    );
    await refresh();
  }

  Future<void> _moveDirectory(LibraryDirectory directory) async {
    final chosen = await Navigator.of(context).push<DirectoryChoice>(
      MaterialPageRoute<DirectoryChoice>(
        builder: (_) => DirectoryPickerPage(
          api: widget.api,
          onUnauthorized: widget.onUnauthorized,
          title: '把“${directory.name}”移到',
          excludedIds: <String>{directory.id},
        ),
      ),
    );
    if (chosen == null) return;
    await _run(
      () => widget.api.patch('/directories/${directory.id}',
          body: {'parentId': chosen.id}),
      failure: '目录没有移动',
      conflict: '不能把目录移进它自己的下级',
    );
    await refresh();
  }

  Future<void> _deleteDirectory(LibraryDirectory directory) async {
    final confirmed = await _confirm(
      title: '删除目录“${directory.name}”？',
      message: '其中的下级目录和文件会一起删除。',
    );
    if (!confirmed) return;
    await _runAction(
      () => widget.api.delete('/directories/${directory.id}'),
      failure: '目录没有删除',
      conflict: '这个目录被来源指向，不能删除',
    );
    await refresh();
  }

  Future<void> _renameFile(LibraryFile file) async {
    final name = await _askText(
      title: '重命名文件',
      label: '新名称',
      initial: file.name,
    );
    if (name == null || name.trim().isEmpty) return;
    await _run(
      () => widget.api
          .patch('/files/${file.id}', body: {'name': name.trim()}),
      failure: '文件没有改名',
    );
    await refresh();
  }

  Future<void> _moveFile(LibraryFile file) async {
    final chosen = await Navigator.of(context).push<DirectoryChoice>(
      MaterialPageRoute<DirectoryChoice>(
        builder: (_) => DirectoryPickerPage(
          api: widget.api,
          onUnauthorized: widget.onUnauthorized,
          title: '把“${file.name}”移到',
        ),
      ),
    );
    if (chosen == null) return;
    await _run(
      () => widget.api
          .patch('/files/${file.id}', body: {'directoryId': chosen.id}),
      failure: '文件没有移动',
    );
    await refresh();
  }

  Future<void> _deleteFile(LibraryFile file) async {
    final confirmed = await _confirm(
      title: '删除“${file.name}”？',
      message: '原件和已经生成的可观看版本会一起去掉。',
    );
    if (!confirmed) return;
    await _runAction(
      () => widget.api.delete('/files/${file.id}'),
      failure: '文件没有删除',
    );
    await refresh();
  }

  Future<void> _writeTags(LibraryFile file) async {
    final raw = await _askText(
      title: '给“${file.name}”写标签',
      label: '标签（用空格或逗号分开）',
      initial: file.tags.join(' '),
      confirmLabel: '写下',
    );
    if (raw == null) return;
    final tags = raw
        .split(RegExp(r'[\s,，]+'))
        .map((word) => word.trim())
        .where((word) => word.isNotEmpty)
        .toList();
    final saved = await _run(
      () => widget.api.put('/files/${file.id}/tags', body: {'tags': tags}),
      failure: '标签没有写上',
    );
    if (saved == null) return;
    _replaceFile(LibraryFile.fromJson(saved));
  }

  void _replaceFile(LibraryFile saved) {
    if (!mounted) return;
    final level = _level;
    if (level == null) return;
    setState(() {
      _stack[_stack.length - 1] = level.withFile(saved);
    });
  }

  Future<void> _downloadOriginal(LibraryFile file) async {
    setState(() {
      _working = true;
      _error = null;
    });
    String? temporary;
    try {
      temporary = await LocalFiles.temporaryPath(file.name);
      await widget.api
          .downloadTo('/files/${file.id}/original', filePath: temporary);
      final location = await LocalFiles.save(path: temporary, name: file.name);
      _notice('已下载到$location');
    } on MobileApiException catch (exception) {
      if (exception.expired) {
        await widget.onUnauthorized();
      } else if (mounted) {
        setState(() => _error = '原件没有下载');
      }
    } on LocalFilesException catch (exception) {
      if (mounted) setState(() => _error = exception.message);
    } catch (_) {
      if (mounted) setState(() => _error = '无法连接服务器，请稍后重试');
    } finally {
      await LocalFiles.discard(temporary);
      if (mounted) setState(() => _working = false);
    }
  }

  Future<void> _openDirectoryTools() async {
    final level = _level;
    final insideDirectory = level?.directoryId != null;
    final action = await showModalBottomSheet<String>(
      context: context,
      builder: (sheetContext) => SafeArea(
        child: ListView(
          shrinkWrap: true,
          children: [
            ListTile(
              leading: const Icon(Icons.upload_file),
              title: Text(insideDirectory ? '上传到这个目录' : '放进根目录'),
              onTap: () => Navigator.of(sheetContext).pop('upload'),
            ),
            ListTile(
              leading: const Icon(Icons.create_new_folder_outlined),
              title: const Text('新建目录'),
              onTap: () => Navigator.of(sheetContext).pop('create'),
            ),
            if (insideDirectory)
              ListTile(
                leading: const Icon(Icons.drive_file_rename_outline),
                title: const Text('重命名当前目录'),
                onTap: () => Navigator.of(sheetContext).pop('rename'),
              ),
            if (insideDirectory)
              ListTile(
                leading: const Icon(Icons.delete_outline),
                title: const Text('删除当前目录'),
                onTap: () => Navigator.of(sheetContext).pop('delete'),
              ),
          ],
        ),
      ),
    );
    switch (action) {
      case 'upload':
        await uploadToCurrentDirectory();
      case 'create':
        await _createDirectory();
      case 'rename':
        await _renameLevel();
      case 'delete':
        await _deleteLevel();
    }
  }

  Future<String?> _askText({
    required String title,
    required String label,
    String? initial,
    String confirmLabel = '确定',
  }) {
    final controller = TextEditingController(text: initial ?? '');
    return showDialog<String>(
      context: context,
      builder: (dialogContext) => AlertDialog(
        title: Text(title),
        content: TextField(
          controller: controller,
          autofocus: true,
          decoration: InputDecoration(labelText: label),
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.of(dialogContext).pop(),
            child: const Text('取消'),
          ),
          FilledButton(
            onPressed: () => Navigator.of(dialogContext).pop(controller.text),
            child: Text(confirmLabel),
          ),
        ],
      ),
    );
  }

  Future<bool> _confirm({
    required String title,
    required String message,
    String confirmLabel = '删除',
  }) async {
    final confirmed = await showDialog<bool>(
      context: context,
      builder: (dialogContext) => AlertDialog(
        title: Text(title),
        content: Text(message),
        actions: [
          TextButton(
            onPressed: () => Navigator.of(dialogContext).pop(false),
            child: const Text('取消'),
          ),
          FilledButton(
            onPressed: () => Navigator.of(dialogContext).pop(true),
            child: Text(confirmLabel),
          ),
        ],
      ),
    );
    return confirmed == true;
  }

  void _notice(String message) {
    if (!mounted) return;
    ScaffoldMessenger.of(context)
      ..hideCurrentSnackBar()
      ..showSnackBar(SnackBar(content: Text(message)));
  }

  @override
  Widget build(BuildContext context) {
    final level = _level;
    return Scaffold(
      appBar: AppBar(
        title: Text(level?.title ?? '资源库'),
        leading: _stack.length > 1
            ? IconButton(
                icon: const Icon(Icons.arrow_back),
                onPressed: () => setState(() => _stack.removeLast()),
              )
            : null,
        actions: [
          if (widget.administrator)
            IconButton(
              tooltip: '目录维护',
              onPressed: _working ? null : _openDirectoryTools,
              icon: _working
                  ? const SizedBox(
                      width: 18,
                      height: 18,
                      child: CircularProgressIndicator(strokeWidth: 2),
                    )
                  : const Icon(Icons.create_new_folder_outlined),
            ),
        ],
      ),
      body: _bootFailed && level == null
          ? Center(
              child: Padding(
                padding: const EdgeInsets.all(24),
                child: Column(
                  mainAxisSize: MainAxisSize.min,
                  children: [
                    Text(_error ?? '资源库没有加载'),
                    const SizedBox(height: 16),
                    FilledButton(
                      onPressed: refresh,
                      child: const Text('重试'),
                    ),
                  ],
                ),
              ),
            )
          : _loading && level == null
              ? const Center(child: CircularProgressIndicator())
              : RefreshIndicator(
                  onRefresh: refresh,
                  child: ListView(
                    physics: const AlwaysScrollableScrollPhysics(),
                    padding: const EdgeInsets.fromLTRB(16, 16, 16, 96),
                    children: [
                      if (_error != null)
                        ListTile(
                          leading: const Icon(Icons.error_outline),
                          title: Text(_error!),
                          trailing: IconButton(
                            tooltip: '收起',
                            icon: const Icon(Icons.close),
                            onPressed: () => setState(() => _error = null),
                          ),
                        ),
                      if (level != null) ..._levelChildren(level),
                    ],
                  ),
                ),
    );
  }

  List<Widget> _levelChildren(_Level level) {
    final atRoot = level.directoryId == null;
    if (atRoot) {
      if (level.directories.isEmpty) {
        return const [ListTile(title: Text('这一层没有目录'))];
      }
      return [
        for (final directory in level.directories) _directoryTile(directory),
      ];
    }
    if (level.directories.isEmpty && level.files.isEmpty) {
      return const [ListTile(title: Text('这一层是空的'))];
    }
    return [
      for (final directory in level.directories) _directoryTile(directory),
      for (final file in level.files) _fileTile(file),
      if (level.files.length < level.fileTotal)
        ListTile(
          title: Text(_loadingMore ? '加载中…' : '加载更多'),
          onTap: _loadingMore ? null : _loadMoreFiles,
        ),
    ];
  }

  Widget _directoryTile(LibraryDirectory directory) => ListTile(
        leading: const Icon(Icons.folder_outlined),
        title: Text(directory.name),
        onTap: () => _open(directory),
        trailing: widget.administrator
            ? PopupMenuButton<String>(
                tooltip: '目录操作',
                onSelected: (choice) {
                  switch (choice) {
                    case 'rename':
                      _renameDirectory(directory);
                    case 'move':
                      _moveDirectory(directory);
                    case 'delete':
                      _deleteDirectory(directory);
                  }
                },
                itemBuilder: (_) => const [
                  PopupMenuItem(value: 'rename', child: Text('改名')),
                  PopupMenuItem(value: 'move', child: Text('移动')),
                  PopupMenuItem(value: 'delete', child: Text('删除')),
                ],
              )
            : const Icon(Icons.chevron_right),
      );

  Widget _fileTile(LibraryFile file) {
    final status = switch (file.videoStatus) {
      'PENDING' => '转码中',
      'FAILED' => '转码失败',
      _ => null,
    };
    final details = [
      if (file.tags.isNotEmpty) file.tags.join(' · '),
      if (status != null) status,
      if (widget.administrator && (file.transcodeError ?? '').isNotEmpty)
        file.transcodeError!,
    ];
    return ListTile(
      leading: Icon(file.watchable
          ? Icons.video_file_outlined
          : Icons.insert_drive_file_outlined),
      title: Text(file.name),
      subtitle: details.isEmpty ? null : Text(details.join('  |  ')),
      onTap: () => openLibraryFile(
        context,
        file: file,
        apiBaseUrl: widget.apiBaseUrl,
        token: widget.token,
        onUnauthorized: widget.onUnauthorized,
      ),
      trailing: Row(
        mainAxisSize: MainAxisSize.min,
        children: [
          if (file.canPreview)
            IconButton(
              tooltip: '预览',
              onPressed: () => openLibraryFile(
                context,
                file: file,
                apiBaseUrl: widget.apiBaseUrl,
                token: widget.token,
                onUnauthorized: widget.onUnauthorized,
              ),
              icon: const Icon(Icons.visibility_outlined),
            ),
          if (file.watchable)
            IconButton(
              tooltip: '播放',
              onPressed: () => openLibraryFile(
                context,
                file: file,
                apiBaseUrl: widget.apiBaseUrl,
                token: widget.token,
                onUnauthorized: widget.onUnauthorized,
              ),
              icon: const Icon(Icons.play_circle_outline),
            ),
          if (widget.administrator)
            PopupMenuButton<String>(
              tooltip: '文件操作',
              onSelected: (choice) {
                switch (choice) {
                  case 'tags':
                    _writeTags(file);
                  case 'rename':
                    _renameFile(file);
                  case 'move':
                    _moveFile(file);
                  case 'download':
                    _downloadOriginal(file);
                  case 'delete':
                    _deleteFile(file);
                }
              },
              itemBuilder: (_) => const [
                PopupMenuItem(value: 'tags', child: Text('写标签')),
                PopupMenuItem(value: 'rename', child: Text('改名')),
                PopupMenuItem(value: 'move', child: Text('移动')),
                PopupMenuItem(value: 'download', child: Text('下载原件')),
                PopupMenuItem(value: 'delete', child: Text('删除')),
              ],
            ),
        ],
      ),
    );
  }
}

class _Level {
  const _Level({
    required this.title,
    required this.files,
    required this.directories,
    required this.fileTotal,
    required this.filePage,
    required this.fileSize,
    this.directoryId,
  });

  final String title;
  final List<LibraryFile> files;
  final List<LibraryDirectory> directories;
  final int fileTotal;
  final int filePage;
  final int fileSize;
  final String? directoryId;

  factory _Level.fromJson(
    Map<String, dynamic> json, {
    required String title,
    String? directoryId,
  }) {
    final files = (json['files'] as List<dynamic>? ?? [])
        .map((value) => LibraryFile.fromJson(value as Map<String, dynamic>))
        .toList();
    return _Level(
      title: json['name'] as String? ?? title,
      files: files,
      directories: (json['directories'] as List<dynamic>? ?? [])
          .map((value) =>
              LibraryDirectory.fromJson(value as Map<String, dynamic>))
          .toList(),
      fileTotal: (json['total'] as num?)?.toInt() ?? files.length,
      filePage: (json['page'] as num?)?.toInt() ?? 0,
      fileSize: (json['size'] as num?)?.toInt() ?? 50,
      directoryId: directoryId,
    );
  }

  _Level withFile(LibraryFile saved) => _Level(
        title: title,
        files: files.map((file) => file.id == saved.id ? saved : file).toList(),
        directories: directories,
        fileTotal: fileTotal,
        filePage: filePage,
        fileSize: fileSize,
        directoryId: directoryId,
      );

  _Level appendFiles(_Level more) => _Level(
        title: title,
        files: <LibraryFile>[...files, ...more.files],
        directories: directories,
        fileTotal: more.fileTotal,
        filePage: more.filePage,
        fileSize: more.fileSize,
        directoryId: directoryId,
      );
}
