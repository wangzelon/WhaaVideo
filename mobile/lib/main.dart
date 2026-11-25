import 'package:material_ui/material_ui.dart';

import 'account_page.dart';
import 'app_storage.dart';
import 'directory_picker_page.dart';
import 'home_page.dart';
import 'library_file.dart';
import 'library_page.dart';
import 'local_files.dart';
import 'mobile_api.dart';
import 'my_page.dart';
import 'server_address.dart';
import 'server_settings_page.dart';
import 'source_page.dart';

void main() => runApp(const WhaaVideoApp());

class WhaaVideoApp extends StatelessWidget {
  const WhaaVideoApp({super.key});

  @override
  Widget build(BuildContext context) => MaterialApp(
        title: 'WhaaVideo',
        theme: ThemeData(
            colorSchemeSeed: const Color(0xff315d52), useMaterial3: true),
        home: const AppShell(),
      );
}

enum _ShellTab { home, library, maintenance, my }

class AppShell extends StatefulWidget {
  const AppShell({super.key});

  @override
  State<AppShell> createState() => _AppShellState();
}

class _AppShellState extends State<AppShell> {
  final _loginNameController = TextEditingController();
  final _password = TextEditingController();
  final _libraryKey = GlobalKey<LibraryPageState>();
  final _homeKey = GlobalKey<_HomeRefreshState>();

  String _baseUrl = defaultApiBaseUrl;
  String? _token;
  String _loginName = '';
  String? _accountKind;
  String? _error;
  String? _sessionError;
  bool _loading = false;
  bool _restoring = true;
  bool _uploading = false;
  _ShellTab _tab = _ShellTab.home;

  MobileApi? get _api =>
      _token == null ? null : MobileApi(baseUrl: _baseUrl, token: _token!);

  bool get _administrator => _accountKind == 'ADMINISTRATOR';

  @override
  void initState() {
    super.initState();
    _restore();
  }

  @override
  void dispose() {
    _loginNameController.dispose();
    _password.dispose();
    super.dispose();
  }

  Future<void> _restore() async {
    final baseUrl = await readServerBaseUrl();
    final token = await readLoginToken();
    final loginName = await readLoginName() ?? '';
    if (!mounted) return;
    setState(() {
      _baseUrl = baseUrl;
      _loginName = loginName;
      if (loginName.isNotEmpty) {
        _loginNameController.text = loginName;
      }
    });
    if (token == null) {
      setState(() => _restoring = false);
      return;
    }
    setState(() => _token = token);
    await _bootstrapSession();
    if (mounted) setState(() => _restoring = false);
  }

  Future<void> _bootstrapSession() async {
    final api = _api;
    if (api == null) return;
    setState(() => _sessionError = null);
    try {
      final data = await api.get('/home');
      if (!mounted) return;
      setState(() {
        _accountKind = data['accountKind'] as String? ?? '';
        _sessionError = null;
        _tab = _ShellTab.home;
      });
    } on MobileApiException catch (exception) {
      if (exception.expired) {
        await _expireSession();
        if (mounted) {
          setState(() => _error = '登录已过期，请重新登录');
        }
        return;
      }
      if (mounted) {
        setState(() => _sessionError = exception.message);
      }
    } catch (_) {
      if (mounted) {
        setState(() => _sessionError = '无法连接服务器，请稍后重试');
      }
    }
  }

  Future<void> _login() async {
    setState(() {
      _loading = true;
      _error = null;
    });
    final loginName = _loginNameController.text.trim();
    try {
      final token = await MobileApi.login(
        baseUrl: _baseUrl,
        loginName: loginName,
        password: _password.text,
      );
      await saveLoginToken(token);
      await saveLoginName(loginName);
      if (!mounted) return;
      setState(() {
        _token = token;
        _loginName = loginName;
        _password.clear();
      });
      await _bootstrapSession();
    } on MobileApiException catch (exception) {
      if (mounted) setState(() => _error = exception.message);
    } catch (_) {
      if (mounted) setState(() => _error = '无法连接服务器，请稍后重试');
    } finally {
      if (mounted) setState(() => _loading = false);
    }
  }

  Future<void> _logout({bool localOnly = false}) async {
    final api = _api;
    if (!localOnly && api != null) {
      await api.endLogin();
    }
    await clearLoginToken();
    await clearLoginName();
    if (mounted) {
      setState(() {
        _token = null;
        _accountKind = null;
        _sessionError = null;
        _tab = _ShellTab.home;
        _uploading = false;
      });
    }
  }

  Future<void> _expireSession() async {
    await _logout(localOnly: true);
    if (mounted) {
      Navigator.of(context).popUntil((route) => route.isFirst);
    }
  }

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
    await clearLoginName();
    if (!mounted) return;
    setState(() {
      _baseUrl = chosen;
      _token = null;
      _accountKind = null;
      _loginName = '';
      _sessionError = null;
      _error = null;
      _tab = _ShellTab.home;
    });
    _notice(wasLoggedIn ? '服务器已改为 $chosen，请重新登录' : '服务器已改为 $chosen');
  }

  Future<void> _uploadFromCenter() async {
    final api = _api;
    if (api == null || _uploading) return;

    final destination = await Navigator.of(context).push<DirectoryChoice>(
      MaterialPageRoute<DirectoryChoice>(
        builder: (_) => DirectoryPickerPage(
          api: api,
          onUnauthorized: _expireSession,
          title: '上传到哪个目录',
        ),
      ),
    );
    if (destination == null) return;

    PickedLocalFile? picked;
    try {
      picked = await LocalFiles.pick();
    } on LocalFilesException catch (exception) {
      _notice(exception.message);
      return;
    }
    if (picked == null) return;

    setState(() => _uploading = true);
    _notice('“${picked.name}”正在后台上传，可切换到其他应用');
    try {
      await api.upload(
        '/files',
        filePath: picked.path,
        filename: picked.name,
        fields: {
          if (!destination.isRoot) 'directoryId': destination.id,
        },
      );
      _notice('“${picked.name}”已入库');
      await _libraryKey.currentState?.refresh();
      _homeKey.currentState?.reload();
    } on MobileApiException catch (exception) {
      if (exception.expired) {
        await _expireSession();
      } else {
        _notice(exception.message);
      }
    } catch (_) {
      _notice('无法连接服务器，请稍后重试');
    } finally {
      await LocalFiles.discard(picked.path);
      if (mounted) setState(() => _uploading = false);
    }
  }

  Future<void> _openSources() async {
    final api = _api;
    if (api == null) return;
    await Navigator.of(context).push<void>(MaterialPageRoute<void>(
      builder: (_) => SourcePage(api: api, onUnauthorized: _expireSession),
    ));
  }

  Future<void> _openAccounts() async {
    final api = _api;
    if (api == null) return;
    await Navigator.of(context).push<void>(MaterialPageRoute<void>(
      builder: (_) => AccountPage(api: api, onUnauthorized: _expireSession),
    ));
  }

  void _notice(String message) {
    if (!mounted) return;
    ScaffoldMessenger.of(context)
      ..hideCurrentSnackBar()
      ..showSnackBar(SnackBar(content: Text(message)));
  }

  void _selectTab(_ShellTab tab) {
    if (!_administrator && tab == _ShellTab.maintenance) return;
    setState(() => _tab = tab);
  }

  @override
  Widget build(BuildContext context) {
    if (_restoring) {
      return const Scaffold(
        body: Center(child: CircularProgressIndicator()),
      );
    }
    if (_token == null) return _loginView();
    if (_sessionError != null && _accountKind == null) {
      return Scaffold(
        body: Center(
          child: Padding(
            padding: const EdgeInsets.all(24),
            child: Column(
              mainAxisSize: MainAxisSize.min,
              children: [
                Text(_sessionError!, textAlign: TextAlign.center),
                const SizedBox(height: 16),
                FilledButton(
                  onPressed: () async {
                    setState(() => _loading = true);
                    await _bootstrapSession();
                    if (mounted) setState(() => _loading = false);
                  },
                  child: _loading
                      ? const SizedBox(
                          width: 20,
                          height: 20,
                          child: CircularProgressIndicator(strokeWidth: 2),
                        )
                      : const Text('重试'),
                ),
                TextButton(
                  onPressed: () => _logout(localOnly: true),
                  child: const Text('返回登录'),
                ),
              ],
            ),
          ),
        ),
      );
    }

    final api = _api!;
    return Scaffold(
      body: IndexedStack(
        index: _tabIndex,
        children: [
          _HomeRefresh(
            key: _homeKey,
            child: HomePage(
              api: api,
              apiBaseUrl: _baseUrl,
              token: _token!,
              onUnauthorized: _expireSession,
            ),
          ),
          LibraryPage(
            key: _libraryKey,
            api: api,
            apiBaseUrl: _baseUrl,
            token: _token!,
            administrator: _administrator,
            onUnauthorized: _expireSession,
          ),
          if (_administrator) _maintenanceView(),
          MyPage(
            loginName: _loginName,
            baseUrl: _baseUrl,
            accountKind: _accountKind ?? '',
            onOpenServerSettings: _openServerSettings,
            onLogout: _logout,
          ),
        ],
      ),
      bottomNavigationBar: _bottomBar(),
    );
  }

  int get _tabIndex {
    if (_administrator) {
      return switch (_tab) {
        _ShellTab.home => 0,
        _ShellTab.library => 1,
        _ShellTab.maintenance => 2,
        _ShellTab.my => 3,
      };
    }
    return switch (_tab) {
      _ShellTab.home => 0,
      _ShellTab.library => 1,
      _ShellTab.my => 2,
      _ShellTab.maintenance => 0,
    };
  }

  Widget _maintenanceView() => Scaffold(
        appBar: AppBar(title: const Text('维护')),
        body: ListView(
          children: [
            ListTile(
              leading: const Icon(Icons.cloud_download_outlined),
              title: const Text('来源'),
              subtitle: const Text('爬取入库与周期执行'),
              trailing: const Icon(Icons.chevron_right),
              onTap: _openSources,
            ),
            ListTile(
              leading: const Icon(Icons.manage_accounts_outlined),
              title: const Text('账号管理'),
              subtitle: const Text('创建、停用与重设口令'),
              trailing: const Icon(Icons.chevron_right),
              onTap: _openAccounts,
            ),
            const Divider(),
            const ListTile(
              title: Text('目录与文件维护'),
              subtitle: Text('在「资源库」里对当前目录或单个文件操作'),
            ),
          ],
        ),
      );

  Widget _bottomBar() {
    if (_administrator) {
      return NavigationBar(
        selectedIndex: switch (_tab) {
          _ShellTab.home => 0,
          _ShellTab.library => 1,
          _ShellTab.maintenance => 3,
          _ShellTab.my => 4,
        },
        onDestinationSelected: (index) {
          switch (index) {
            case 0:
              _selectTab(_ShellTab.home);
            case 1:
              _selectTab(_ShellTab.library);
            case 2:
              _uploadFromCenter();
            case 3:
              _selectTab(_ShellTab.maintenance);
            case 4:
              _selectTab(_ShellTab.my);
          }
        },
        destinations: [
          const NavigationDestination(
            icon: Icon(Icons.home_outlined),
            selectedIcon: Icon(Icons.home),
            label: '首页',
          ),
          const NavigationDestination(
            icon: Icon(Icons.folder_outlined),
            selectedIcon: Icon(Icons.folder),
            label: '资源库',
          ),
          NavigationDestination(
            icon: _uploading
                ? const SizedBox(
                    width: 24,
                    height: 24,
                    child: CircularProgressIndicator(strokeWidth: 2),
                  )
                : const Icon(Icons.add_circle_outline),
            selectedIcon: const Icon(Icons.add_circle),
            label: '上传',
          ),
          const NavigationDestination(
            icon: Icon(Icons.build_outlined),
            selectedIcon: Icon(Icons.build),
            label: '维护',
          ),
          const NavigationDestination(
            icon: Icon(Icons.person_outline),
            selectedIcon: Icon(Icons.person),
            label: '我的',
          ),
        ],
      );
    }

    return NavigationBar(
      selectedIndex: switch (_tab) {
        _ShellTab.home => 0,
        _ShellTab.library => 1,
        _ShellTab.my => 2,
        _ShellTab.maintenance => 0,
      },
      onDestinationSelected: (index) {
        switch (index) {
          case 0:
            _selectTab(_ShellTab.home);
          case 1:
            _selectTab(_ShellTab.library);
          case 2:
            _selectTab(_ShellTab.my);
        }
      },
      destinations: const [
        NavigationDestination(
          icon: Icon(Icons.home_outlined),
          selectedIcon: Icon(Icons.home),
          label: '首页',
        ),
        NavigationDestination(
          icon: Icon(Icons.folder_outlined),
          selectedIcon: Icon(Icons.folder),
          label: '资源库',
        ),
        NavigationDestination(
          icon: Icon(Icons.person_outline),
          selectedIcon: Icon(Icons.person),
          label: '我的',
        ),
      ],
    );
  }

  Widget _loginView() => Scaffold(
        body: Center(
          child: ConstrainedBox(
            constraints: const BoxConstraints(maxWidth: 420),
            child: Padding(
              padding: const EdgeInsets.all(24),
              child: Column(
                mainAxisSize: MainAxisSize.min,
                children: [
                  const Text('WhaaVideo', style: TextStyle(fontSize: 28)),
                  const SizedBox(height: 24),
                  TextField(
                    controller: _loginNameController,
                    decoration: const InputDecoration(labelText: '登录名'),
                    textInputAction: TextInputAction.next,
                    enabled: !_loading,
                  ),
                  TextField(
                    controller: _password,
                    decoration: const InputDecoration(labelText: '口令'),
                    obscureText: true,
                    enabled: !_loading,
                    onSubmitted: (_) {
                      if (!_loading) _login();
                    },
                  ),
                  if (_error != null)
                    Padding(
                      padding: const EdgeInsets.fromLTRB(0, 12, 0, 0),
                      child: Text(
                        _error!,
                        style: const TextStyle(color: Colors.red),
                        textAlign: TextAlign.center,
                      ),
                    ),
                  const SizedBox(height: 16),
                  SizedBox(
                    width: double.infinity,
                    child: FilledButton(
                      onPressed: _loading ? null : _login,
                      child: _loading
                          ? const SizedBox(
                              width: 22,
                              height: 22,
                              child: CircularProgressIndicator(
                                strokeWidth: 2,
                                color: Colors.white,
                              ),
                            )
                          : const Text('登录'),
                    ),
                  ),
                  const SizedBox(height: 8),
                  TextButton.icon(
                    onPressed: _loading ? null : _openServerSettings,
                    icon: const Icon(Icons.dns_outlined),
                    label: Text(
                      '服务器：$_baseUrl',
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                    ),
                  ),
                ],
              ),
            ),
          ),
        ),
      );
}

/// Lets the shell ask the home feed to reload after an upload without knowing
/// HomePage's private state type.
class _HomeRefresh extends StatefulWidget {
  const _HomeRefresh({required this.child, super.key});

  final Widget child;

  @override
  State<_HomeRefresh> createState() => _HomeRefreshState();
}

class _HomeRefreshState extends State<_HomeRefresh> {
  int _generation = 0;

  void reload() => setState(() => _generation++);

  @override
  Widget build(BuildContext context) => KeyedSubtree(
        key: ValueKey<int>(_generation),
        child: widget.child,
      );
}
