import 'dart:convert';

import 'package:flutter_secure_storage/flutter_secure_storage.dart';
import 'package:http/http.dart' as http;
import 'package:material_ui/material_ui.dart';

import 'file_search_page.dart';
import 'library_file.dart';
import 'office_preview_page.dart';
import 'video_playback_page.dart';

const apiBaseUrl = String.fromEnvironment(
  'WHAA_API_BASE_URL',
  defaultValue: 'http://10.0.2.2:8080',
);
const secureStorage = FlutterSecureStorage();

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
  final List<_Level> _stack = [];
  String? _token;
  String? _error;
  bool _loading = false;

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
    final token = await secureStorage.read(key: 'login-token');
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
      final response = await http.post(Uri.parse('$apiBaseUrl/logins'),
          headers: {'Content-Type': 'application/json'},
          body: jsonEncode({
            'loginName': _loginName.text.trim(),
            'password': _password.text
          }));
      if (response.statusCode != 200) throw Exception('登录名或口令不正确');
      _token = (jsonDecode(response.body) as Map<String, dynamic>)['token']
          as String;
      await secureStorage.write(key: 'login-token', value: _token);
      await _loadHome();
    } catch (e) {
      _error = e.toString().replaceFirst('Exception: ', '');
    } finally {
      if (mounted) setState(() => _loading = false);
    }
  }

  Future<void> _loadHome() async {
    final data = await _get('/home');
    if (data == null) return;
    _stack
      ..clear()
      ..add(_Level.fromJson(data, title: '首页'));
    if (mounted) setState(() {});
  }

  Future<void> _open(_Directory directory) async {
    setState(() {
      _loading = true;
      _error = null;
    });
    final data = await _get('/directories/${directory.id}');
    if (data != null && mounted) {
      setState(() => _stack.add(_Level.fromJson(data,
          title: directory.name, directoryId: directory.id)));
    }
    if (mounted) setState(() => _loading = false);
  }

  Future<void> _refresh() async {
    if (_stack.length <= 1) {
      await _loadHome();
      return;
    }
    final id = _stack.last.directoryId;
    final data = await _get('/directories/$id');
    if (data != null && mounted) {
      setState(() => _stack[_stack.length - 1] =
          _Level.fromJson(data, title: _stack.last.title, directoryId: id));
    }
  }

  Future<Map<String, dynamic>?> _get(String path) async {
    try {
      final response = await http.get(Uri.parse('$apiBaseUrl$path'),
          headers: {'Authorization': 'Bearer $_token'});
      if (response.statusCode == 401) {
        await _logout(localOnly: true);
        return null;
      }
      if (response.statusCode != 200) {
        throw Exception('加载失败（${response.statusCode}）');
      }
      return jsonDecode(response.body) as Map<String, dynamic>;
    } catch (e) {
      if (mounted) {
        setState(() => _error = e.toString().replaceFirst('Exception: ', ''));
      }
      return null;
    }
  }

  Future<void> _logout({bool localOnly = false}) async {
    if (!localOnly && _token != null) {
      try {
        await http.delete(Uri.parse('$apiBaseUrl/logins/current'),
            headers: {'Authorization': 'Bearer $_token'});
      } catch (_) {}
    }
    await secureStorage.delete(key: 'login-token');
    if (mounted) {
      setState(() {
        _token = null;
        _stack.clear();
      });
    }
  }

  @override
  Widget build(BuildContext context) {
    if (_token == null) return _loginView();
    final level = _stack.isEmpty ? null : _stack.last;
    return Scaffold(
      appBar: AppBar(
          title: Text(level?.title ?? 'WhaaVideo'),
          leading: _stack.length > 1
              ? IconButton(
                  icon: const Icon(Icons.arrow_back),
                  onPressed: () => setState(() => _stack.removeLast()))
              : null,
          actions: [
            IconButton(
              tooltip: '搜索',
              onPressed: _openSearch,
              icon: const Icon(Icons.search),
            ),
            IconButton(
                tooltip: '退出',
                onPressed: _logout,
                icon: const Icon(Icons.logout))
          ]),
      body: _loading && level == null
          ? const Center(child: CircularProgressIndicator())
          : RefreshIndicator(
              onRefresh: _refresh,
              child: ListView(
                  physics: const AlwaysScrollableScrollPhysics(),
                  padding: const EdgeInsets.all(16),
                  children: [
                    if (_error != null)
                      ListTile(
                          leading: const Icon(Icons.error_outline),
                          title: Text(_error!)),
                    if (level == null)
                      const Center(child: CircularProgressIndicator()),
                    if (level != null &&
                        level.files.isEmpty &&
                        level.directories.isEmpty)
                      const ListTile(title: Text('这一层是空的')),
                    if (level != null) ...[
                      for (final file in level.files) _fileTile(file),
                      for (final directory in level.directories)
                        ListTile(
                            leading: const Icon(Icons.folder_outlined),
                            title: Text(directory.name),
                            trailing: const Icon(Icons.chevron_right),
                            onTap: () => _open(directory)),
                    ],
                  ]),
            ),
    );
  }

  Future<void> _openSearch() async {
    final token = _token;
    if (token == null) return;
    await Navigator.of(context).push(MaterialPageRoute<void>(
      builder: (_) => FileSearchPage(
        apiBaseUrl: apiBaseUrl,
        token: token,
        onUnauthorized: _expireSession,
      ),
    ));
  }

  Future<void> _expireSession() async {
    await _logout(localOnly: true);
    if (mounted) {
      Navigator.of(context).popUntil((route) => route.isFirst);
    }
  }

  Widget _fileTile(LibraryFile file) {
    final actions = <Widget>[
      if (file.previewable)
        IconButton(
          tooltip: '预览',
          onPressed: () => Navigator.of(context).push(MaterialPageRoute<void>(
            builder: (_) => OfficePreviewPage(
              apiBaseUrl: apiBaseUrl,
              token: _token!,
              file: file,
              onUnauthorized: _expireSession,
            ),
          )),
          icon: const Icon(Icons.visibility_outlined),
        ),
      if (file.watchable)
        IconButton(
          tooltip: '播放',
          onPressed: () => Navigator.of(context).push(MaterialPageRoute<void>(
            builder: (_) => VideoPlaybackPage(
              apiBaseUrl: apiBaseUrl,
              token: _token!,
              file: file,
              onUnauthorized: _expireSession,
            ),
          )),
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
      title: Text(file.name),
      subtitle: details.isEmpty ? null : Text(details.join('  |  ')),
      trailing: actions.isEmpty ? null : Wrap(children: actions),
    );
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
            ])),
      )));
}

class _Level {
  const _Level(
      {required this.title,
      required this.files,
      required this.directories,
      this.directoryId});
  final String title;
  final List<LibraryFile> files;
  final List<_Directory> directories;
  final String? directoryId;

  factory _Level.fromJson(Map<String, dynamic> json,
          {required String title, String? directoryId}) =>
      _Level(
        title: json['name'] as String? ?? title,
        files: (json['files'] as List<dynamic>? ?? [])
            .map((v) => LibraryFile.fromJson(v as Map<String, dynamic>))
            .toList(),
        directories: (json['directories'] as List<dynamic>? ?? [])
            .map((v) => _Directory.fromJson(v as Map<String, dynamic>))
            .toList(),
        directoryId: directoryId,
      );
}

class _Directory {
  const _Directory(this.id, this.name);
  final String id;
  final String name;
  factory _Directory.fromJson(Map<String, dynamic> json) => _Directory(
        json['id'] as String? ?? '',
        json['name'] as String? ?? '',
      );
}
