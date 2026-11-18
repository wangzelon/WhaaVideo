import 'package:material_ui/material_ui.dart';

import 'account_page.dart';
import 'app_storage.dart';
import 'directory_picker_page.dart';
import 'file_search_page.dart';
import 'image_preview_page.dart';
import 'library_file.dart';
import 'local_files.dart';
import 'mobile_api.dart';
import 'office_preview_page.dart';
import 'server_address.dart';
import 'server_settings_page.dart';
import 'source_page.dart';
import 'text_preview_page.dart';
import 'video_playback_page.dart';

void main() => runApp(const WhaaVideoApp());

class WhaaVideoApp extends StatelessWidget {
  const WhaaVideoApp({super.key});

  @override
  Widget build(BuildContext context) => MaterialApp(
        title: 'WhaaVideo',
        theme: ThemeData(
            colorSchemeSeed: const Color(0xff315d52), useMaterial3: true),
        home: const LibraryPage(),
      );
}

class LibraryPage extends StatefulWidget {
  const LibraryPage({super.key});

  @override
  State<LibraryPage> createState() => _LibraryPageState();
}

class _LibraryPageState extends State<LibraryPage> {
  final _loginName = TextEditingController();
  final _password = TextEditingController();
  final List<_Level> _stack = <_Level>[];
  String _baseUrl = defaultApiBaseUrl;
  String? _token;
  String? _accountKind;
  String? _error;
  bool _loading = false;
  bool _working = false;

  MobileApi? get _api =>
      _token == null ? null : MobileApi(baseUrl: _baseUrl, token: _token!);

  bool get _administrator => _accountKind == 'ADMINISTRATOR';

  _Level? get _level => _stack.isEmpty ? null : _stack.last;

  @override
  void initState() {
    super.initState();
    _restore();
  }

  @override
  void dispose() {
    _loginName.dispose();
    _password.dispose();
    super.dispose();
  }

  Future<void> _restore() async {
    final baseUrl = await readServerBaseUrl();
    if (mounted) setState(() => _baseUrl = baseUrl);
    final token = await readLoginToken();
    if (token != null) {
      _token = token;
      await _loadHome();
    }
    if (mounted) setState(() {});
  }

  Future<void> _login() async {
    setState(() {
      _loading = true;
      _error = null;
    });
    try {
      final token = await MobileApi.login(
        baseUrl: _baseUrl,
        loginName: _loginName.text.trim(),
        password: _password.text,
      );
      _token = token;
      await saveLoginToken(token);
      await _loadHome();
    } on MobileApiException catch (exception) {
      if (mounted) setState(() => _error = exception.message);
    } catch (_) {
      if (mounted) setState(() => _error = '无法连接服务器，请稍后重试');
    } finally {
      if (mounted) setState(() => _loading = false);
    }
  }

  Future<void> _loadHome() async {
    final data = await _run((api) => api.get('/home'), failure: '首页没有加载');
    if (data == null) return;
    _accountKind = data['accountKind'] as String? ?? '';
    _stack
      ..clear()
      ..add(_Level.fromJson(data, title: '首页'));
    if (mounted) setState(() {});
  }

  Future<void> _refresh() async {
    final level = _level;
    if (level == null) {
      await _loadHome();
      return;
    }
    if (level.directoryId == null) {
      await _loadHome();
      return;
    }
    final data = await _run(
      (api) => api.get('/directories/${level.directoryId}'),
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

  Future<void> _open(LibraryDirectory directory) async {
    setState(() {
      _loading = true;
      _error = null;
    });
    final data = await _run(
      (api) => api.get('/directories/${directory.id}'),
      failure: '目录没有打开',
    );
    if (data != null && mounted) {
      setState(() => _stack.add(_Level.fromJson(data,
          title: directory.name, directoryId: directory.id)));
    }
    if (mounted) setState(() => _loading = false);
  }

  Future<Map<String, dynamic>?> _run(
    Future<Map<String, dynamic>> Function(MobileApi api) action, {
    String? failure,
    String? conflict,
  }) async {
    final api = _api;
    if (api == null) return null;
    try {
      return await action(api);
    } on MobileApiException catch (exception) {
      if (exception.expired) {
        await _expireSession();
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

  /// Runs a call that answers with no body, such as deleting a file.
  Future<bool> _runAction(
    Future<void> Function(MobileApi api) action, {
    String? failure,
    String? conflict,
  }) async {
    final api = _api;
    if (api == null) return false;
    try {
      await action(api);
      return true;
    } on MobileApiException catch (exception) {
      if (exception.expired) {
        await _expireSession();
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

  Future<void> _logout({bool localOnly = false}) async {
    final api = _api;
    if (!localOnly && api != null) {
      await api.endLogin();
    }
    await clearLoginToken();
    if (mounted) {
      setState(() {
        _token = null;
        _accountKind = null;
        _stack.clear();
      });
    }
  }

  Future<void> _expireSession() async {
    await _logout(localOnly: true);
    if (mounted) {
      Navigator.of(context).popUntil((route) => route.isFirst);
    }
  }

  /// Opens the settings where the server address is typed in. A new address
  /// means a new server, so the login made against the old one ends.
  Future<void> _openServerSettings() async {
    final chosen = await Navigator.of(context).push<String>(
      MaterialPageRoute<String>(
        builder: (_) => ServerSettingsPage(currentBaseUrl: _baseUrl),
      ),
    );
    if (chosen == null || chosen == _baseUrl) return;
    final wasLoggedIn = _token != null;
    final api = _api;
    if (wasLoggedIn && api != null) {
      await api.endLogin();
    }
    await clearLoginToken();
    if (!mounted) return;
    setState(() {
      _baseUrl = chosen;
      _token = null;
      _accountKind = null;
      _stack.clear();
      _error = null;
    });
    _notice(wasLoggedIn ? '服务器已改为 $chosen，请重新登录' : '服务器已改为 $chosen');
  }

  // ---------------------------------------------------------------- 维护操作

  Future<void> _upload() async {
    final level = _level;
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
    try {
      final api = _api!;
      await api.upload(
        '/files',
        filePath: picked.path,
        filename: picked.name,
        fields: {
          if (level?.directoryId != null) 'directoryId': level!.directoryId!,
        },
      );
      _notice('“${picked.name}”已入库');
      await _refresh();
    } on MobileApiException catch (exception) {
      if (exception.expired) {
        await _expireSession();
      } else if (mounted) {
        setState(() => _error = '文件没有入库');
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
      (api) => api.post('/directories', body: {
        'name': name.trim(),
        if (level?.directoryId != null) 'parentId': level!.directoryId!,
      }),
      failure: '目录没有建成',
      conflict: '同一层已经有这个目录',
    );
    await _refresh();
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
      (api) => api.patch('/directories/${level.directoryId}',
          body: {'name': name.trim()}),
      failure: '目录没有改名',
      conflict: '同一层已经有这个目录',
    );
    await _refresh();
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
    final api = _api;
    if (api == null) return;
    try {
      await api.delete('/directories/${level.directoryId}');
      await _leaveLevel();
    } on MobileApiException catch (exception) {
      if (exception.expired) {
        await _expireSession();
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
      await _refresh();
      return;
    }
    await _loadHome();
  }

  Future<void> _renameDirectory(LibraryDirectory directory) async {
    final name = await _askText(
      title: '重命名目录',
      label: '新名称',
      initial: directory.name,
    );
    if (name == null || name.trim().isEmpty) return;
    await _run(
      (api) => api.patch('/directories/${directory.id}',
          body: {'name': name.trim()}),
      failure: '目录没有改名',
      conflict: '同一层已经有这个目录',
    );
    await _refresh();
  }

  Future<void> _moveDirectory(LibraryDirectory directory) async {
    final api = _api;
    if (api == null) return;
    final chosen = await Navigator.of(context).push<DirectoryChoice>(
      MaterialPageRoute<DirectoryChoice>(
        builder: (_) => DirectoryPickerPage(
          api: api,
          onUnauthorized: _expireSession,
          title: '把“${directory.name}”移到',
          excludedIds: <String>{directory.id},
        ),
      ),
    );
    if (chosen == null) return;
    await _run(
      (api) => api.patch('/directories/${directory.id}',
          body: {'parentId': chosen.id}),
      failure: '目录没有移动',
      conflict: '不能把目录移进它自己的下级',
    );
    await _refresh();
  }

  Future<void> _deleteDirectory(LibraryDirectory directory) async {
    final confirmed = await _confirm(
      title: '删除目录“${directory.name}”？',
      message: '其中的下级目录和文件会一起删除。',
    );
    if (!confirmed) return;
    await _runAction(
      (api) => api.delete('/directories/${directory.id}'),
      failure: '目录没有删除',
      conflict: '这个目录被来源指向，不能删除',
    );
    await _refresh();
  }

  Future<void> _renameFile(LibraryFile file) async {
    final name = await _askText(
      title: '重命名文件',
      label: '新名称',
      initial: file.name,
    );
    if (name == null || name.trim().isEmpty) return;
    await _run(
      (api) => api.patch('/files/${file.id}', body: {'name': name.trim()}),
      failure: '文件没有改名',
    );
    await _refresh();
  }

  Future<void> _moveFile(LibraryFile file) async {
    final api = _api;
    if (api == null) return;
    final chosen = await Navigator.of(context).push<DirectoryChoice>(
      MaterialPageRoute<DirectoryChoice>(
        builder: (_) => DirectoryPickerPage(
          api: api,
          onUnauthorized: _expireSession,
          title: '把“${file.name}”移到',
        ),
      ),
    );
    if (chosen == null) return;
    await _run(
      (api) => api.patch('/files/${file.id}',
          body: {'directoryId': chosen.id}),
      failure: '文件没有移动',
    );
    await _refresh();
  }

  Future<void> _deleteFile(LibraryFile file) async {
    final confirmed = await _confirm(
      title: '删除“${file.name}”？',
      message: '原件和已经生成的可观看版本会一起去掉。',
    );
    if (!confirmed) return;
    await _runAction(
      (api) => api.delete('/files/${file.id}'),
      failure: '文件没有删除',
    );
    await _refresh();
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
      (api) => api.put('/files/${file.id}/tags', body: {'tags': tags}),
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
    final api = _api;
    if (api == null) return;
    setState(() {
      _working = true;
      _error = null;
    });
    String? temporary;
    try {
      temporary = await LocalFiles.temporaryPath(file.name);
      await api.downloadTo('/files/${file.id}/original', filePath: temporary);
      final location = await LocalFiles.save(path: temporary, name: file.name);
      _notice('已下载到$location');
    } on MobileApiException catch (exception) {
      if (exception.expired) {
        await _expireSession();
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

  Future<void> _openSources() async {
    final api = _api;
    if (api == null) return;
    await Navigator.of(context).push<void>(MaterialPageRoute<void>(
      builder: (_) => SourcePage(api: api, onUnauthorized: _expireSession),
    ));
    await _refresh();
  }

  Future<void> _openAccounts() async {
    final api = _api;
    if (api == null) return;
    await Navigator.of(context).push<void>(MaterialPageRoute<void>(
      builder: (_) => AccountPage(api: api, onUnauthorized: _expireSession),
    ));
    await _refresh();
  }

  Future<void> _openSearch() async {
    final token = _token;
    if (token == null) return;
    await Navigator.of(context).push<void>(MaterialPageRoute<void>(
      builder: (_) => FileSearchPage(
        apiBaseUrl: _baseUrl,
        token: token,
        onUnauthorized: _expireSession,
      ),
    ));
  }

  Future<void> _openMaintenance() async {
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
            ListTile(
              leading: const Icon(Icons.cloud_download_outlined),
              title: const Text('来源'),
              onTap: () => Navigator.of(sheetContext).pop('sources'),
            ),
            ListTile(
              leading: const Icon(Icons.manage_accounts_outlined),
              title: const Text('账号管理'),
              onTap: () => Navigator.of(sheetContext).pop('accounts'),
            ),
          ],
        ),
      ),
    );
    switch (action) {
      case 'upload':
        await _upload();
      case 'create':
        await _createDirectory();
      case 'rename':
        await _renameLevel();
      case 'delete':
        await _deleteLevel();
      case 'sources':
        await _openSources();
      case 'accounts':
        await _openAccounts();
    }
  }

  // ------------------------------------------------------------------ 对话框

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

  // --------------------------------------------------------------------- UI

  @override
  Widget build(BuildContext context) {
    if (_token == null) return _loginView();
    final level = _level;
    return Scaffold(
      appBar: AppBar(
        title: Text(level?.title ?? 'WhaaVideo'),
        leading: _stack.length > 1
            ? IconButton(
                icon: const Icon(Icons.arrow_back),
                onPressed: () => setState(() => _stack.removeLast()),
              )
            : null,
        actions: [
          IconButton(
            tooltip: '服务器设置',
            onPressed: _openServerSettings,
            icon: const Icon(Icons.dns_outlined),
          ),
          IconButton(
            tooltip: '搜索',
            onPressed: _openSearch,
            icon: const Icon(Icons.search),
          ),
          IconButton(
            tooltip: '退出',
            onPressed: _logout,
            icon: const Icon(Icons.logout),
          ),
        ],
      ),
      floatingActionButton: _administrator
          ? FloatingActionButton.extended(
              onPressed: _working ? null : _openMaintenance,
              icon: _working
                  ? const SizedBox(
                      width: 18,
                      height: 18,
                      child: CircularProgressIndicator(strokeWidth: 2),
                    )
                  : const Icon(Icons.build_outlined),
              label: const Text('维护'),
            )
          : null,
      body: _loading && level == null
          ? const Center(child: CircularProgressIndicator())
          : RefreshIndicator(
              onRefresh: _refresh,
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
                  if (level == null)
                    const Center(child: CircularProgressIndicator()),
                  if (level != null &&
                      level.files.isEmpty &&
                      level.directories.isEmpty)
                    const ListTile(title: Text('这一层是空的')),
                  if (level != null) ...[
                    for (final file in level.files) _fileTile(file),
                    for (final directory in level.directories)
                      _directoryTile(directory),
                  ],
                ],
              ),
            ),
    );
  }

  Widget _directoryTile(LibraryDirectory directory) => ListTile(
        leading: const Icon(Icons.folder_outlined),
        title: Text(directory.name),
        onTap: () => _open(directory),
        trailing: _administrator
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
      if (_administrator && (file.transcodeError ?? '').isNotEmpty)
        file.transcodeError!,
    ];
    return ListTile(
      leading: Icon(file.watchable
          ? Icons.video_file_outlined
          : Icons.insert_drive_file_outlined),
      title: Text(file.name),
      subtitle: details.isEmpty ? null : Text(details.join('  |  ')),
      trailing: Row(
        mainAxisSize: MainAxisSize.min,
        children: [
          if (file.previewable || file.image || file.text)
            IconButton(
              tooltip: '预览',
              onPressed: () => _openPreview(file),
              icon: const Icon(Icons.visibility_outlined),
            ),
          if (file.watchable)
            IconButton(
              tooltip: '播放',
              onPressed: () => _openPlayback(file),
              icon: const Icon(Icons.play_circle_outline),
            ),
          if (_administrator)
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

  Future<void> _openPreview(LibraryFile file) async {
    final token = _token;
    if (token == null) return;
    final page = file.image
        ? ImagePreviewPage(
            apiBaseUrl: _baseUrl,
            token: token,
            file: file,
          )
        : file.text
            ? TextPreviewPage(
                apiBaseUrl: _baseUrl,
                token: token,
                file: file,
                onUnauthorized: _expireSession,
              )
            : OfficePreviewPage(
                apiBaseUrl: _baseUrl,
                token: token,
                file: file,
                onUnauthorized: _expireSession,
              );
    await Navigator.of(context).push<void>(
      MaterialPageRoute<void>(builder: (_) => page),
    );
  }

  Future<void> _openPlayback(LibraryFile file) async {
    final token = _token;
    if (token == null) return;
    await Navigator.of(context).push<void>(MaterialPageRoute<void>(
      builder: (_) => VideoPlaybackPage(
        apiBaseUrl: _baseUrl,
        token: token,
        file: file,
        onUnauthorized: _expireSession,
      ),
    ));
  }

  Widget _loginView() => Scaffold(
          body: Center(
              child: ConstrainedBox(
        constraints: const BoxConstraints(maxWidth: 420),
        child: Padding(
            padding: const EdgeInsets.all(24),
            child: Column(mainAxisSize: MainAxisSize.min, children: [
              const Text('WhaaVideo', style: TextStyle(fontSize: 28)),
              const SizedBox(height: 24),
              TextField(
                  controller: _loginName,
                  decoration: const InputDecoration(labelText: '登录名'),
                  textInputAction: TextInputAction.next),
              TextField(
                  controller: _password,
                  decoration: const InputDecoration(labelText: '口令'),
                  obscureText: true,
                  onSubmitted: (_) => _login()),
              if (_error != null)
                Padding(
                    padding: const EdgeInsets.all(8),
                    child: Text(_error!,
                        style: const TextStyle(color: Colors.red))),
              const SizedBox(height: 16),
              FilledButton(
                  onPressed: _loading ? null : _login,
                  child: _loading
                      ? const CircularProgressIndicator()
                      : const Text('登录')),
              const SizedBox(height: 8),
              TextButton.icon(
                onPressed: _openServerSettings,
                icon: const Icon(Icons.dns_outlined),
                label: Text(
                  '服务器：$_baseUrl',
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                ),
              ),
            ])),
      )));
}

class _Level {
  const _Level({
    required this.title,
    required this.files,
    required this.directories,
    this.directoryId,
  });

  final String title;
  final List<LibraryFile> files;
  final List<LibraryDirectory> directories;
  final String? directoryId;

  factory _Level.fromJson(Map<String, dynamic> json,
          {required String title, String? directoryId}) =>
      _Level(
        title: json['name'] as String? ?? title,
        files: (json['files'] as List<dynamic>? ?? [])
            .map((value) => LibraryFile.fromJson(value as Map<String, dynamic>))
            .toList(),
        directories: (json['directories'] as List<dynamic>? ?? [])
            .map((value) =>
                LibraryDirectory.fromJson(value as Map<String, dynamic>))
            .toList(),
        directoryId: directoryId,
      );

  _Level withFile(LibraryFile saved) => _Level(
        title: title,
        files: files
            .map((file) => file.id == saved.id ? saved : file)
            .toList(),
        directories: directories,
        directoryId: directoryId,
      );
}
