import 'package:material_ui/material_ui.dart';

import 'mobile_api.dart';

class AccountItem {
  const AccountItem({
    required this.id,
    required this.loginName,
    required this.kind,
    required this.enabled,
  });

  final String id;
  final String loginName;
  final String kind;
  final bool enabled;

  bool get administrator => kind == 'ADMINISTRATOR';

  factory AccountItem.fromJson(Map<String, dynamic> json) => AccountItem(
        id: json['id'] as String? ?? '',
        loginName: json['loginName'] as String? ?? '',
        kind: json['kind'] as String? ?? 'ORDINARY',
        enabled: json['enabled'] as bool? ?? false,
      );
}

/// Lets an administrator create accounts and change their kind, login name,
/// password and enabled state. Accounts are never deleted.
class AccountPage extends StatefulWidget {
  const AccountPage({
    required this.api,
    required this.onUnauthorized,
    super.key,
  });

  final MobileApi api;
  final Future<void> Function() onUnauthorized;

  @override
  State<AccountPage> createState() => _AccountPageState();
}

class _AccountPageState extends State<AccountPage> {
  List<AccountItem> _accounts = const <AccountItem>[];
  bool _loading = true;
  String? _error;
  String? _notice;
  String? _busyId;

  @override
  void initState() {
    super.initState();
    _load();
  }

  Future<void> _load() async {
    try {
      final data = await widget.api.get('/accounts');
      final accounts = (data['accounts'] as List<dynamic>? ?? [])
          .map((item) => AccountItem.fromJson(item as Map<String, dynamic>))
          .toList();
      if (mounted) {
        setState(() {
          _accounts = accounts;
          _loading = false;
          _error = null;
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

  Future<void> _create() async {
    final loginName = TextEditingController();
    final password = TextEditingController();
    var kind = 'ORDINARY';
    final created = await showDialog<bool>(
      context: context,
      builder: (context) => StatefulBuilder(
        builder: (context, setDialogState) => AlertDialog(
          title: const Text('新建账号'),
          content: Column(
            mainAxisSize: MainAxisSize.min,
            children: [
              TextField(
                controller: loginName,
                autofocus: true,
                decoration: const InputDecoration(labelText: '登录名'),
              ),
              TextField(
                controller: password,
                obscureText: true,
                decoration: const InputDecoration(labelText: '初始口令'),
              ),
              DropdownButtonFormField<String>(
                initialValue: kind,
                decoration: const InputDecoration(labelText: '账号类型'),
                items: const [
                  DropdownMenuItem(value: 'ORDINARY', child: Text('普通账号')),
                  DropdownMenuItem(value: 'ADMINISTRATOR', child: Text('管理员账号')),
                ],
                onChanged: (value) =>
                    setDialogState(() => kind = value ?? 'ORDINARY'),
              ),
            ],
          ),
          actions: [
            TextButton(
              onPressed: () => Navigator.of(context).pop(false),
              child: const Text('取消'),
            ),
            FilledButton(
              onPressed: () => Navigator.of(context).pop(true),
              child: const Text('创建'),
            ),
          ],
        ),
      ),
    );
    if (created != true) return;
    try {
      await widget.api.post('/accounts', body: {
        'loginName': loginName.text.trim(),
        'password': password.text,
        'kind': kind,
      });
      if (mounted) setState(() => _notice = '账号已创建');
      await _load();
    } on MobileApiException catch (exception) {
      if (exception.expired) {
        await widget.onUnauthorized();
        return;
      }
      if (mounted) {
        setState(() => _error = exception.statusCode == 409
            ? '登录名已被使用'
            : '账号没有创建');
      }
    } catch (_) {
      if (mounted) setState(() => _error = '无法连接服务器，请稍后重试');
    }
  }

  Future<void> _change(AccountItem account) async {
    final loginName = TextEditingController(text: account.loginName);
    var kind = account.kind;
    final saved = await showDialog<bool>(
      context: context,
      builder: (context) => StatefulBuilder(
        builder: (context, setDialogState) => AlertDialog(
          title: const Text('修改登录名和类型'),
          content: Column(
            mainAxisSize: MainAxisSize.min,
            children: [
              TextField(
                controller: loginName,
                autofocus: true,
                decoration: const InputDecoration(labelText: '登录名'),
              ),
              DropdownButtonFormField<String>(
                initialValue: kind,
                decoration: const InputDecoration(labelText: '账号类型'),
                items: const [
                  DropdownMenuItem(value: 'ORDINARY', child: Text('普通账号')),
                  DropdownMenuItem(value: 'ADMINISTRATOR', child: Text('管理员账号')),
                ],
                onChanged: (value) =>
                    setDialogState(() => kind = value ?? 'ORDINARY'),
              ),
              const SizedBox(height: 8),
              const Text('改登录名或类型后，这个账号的全部登录会失效。'),
            ],
          ),
          actions: [
            TextButton(
              onPressed: () => Navigator.of(context).pop(false),
              child: const Text('取消'),
            ),
            FilledButton(
              onPressed: () => Navigator.of(context).pop(true),
              child: const Text('保存'),
            ),
          ],
        ),
      ),
    );
    if (saved != true) return;
    await _patch(
      account,
      body: {'loginName': loginName.text.trim(), 'kind': kind},
      conflict: '不能修改自己的类型，也不能把最后一名管理员改成普通账号',
      failure: '账号修改没有保存',
    );
  }

  Future<void> _resetPassword(AccountItem account) async {
    final password = TextEditingController();
    final saved = await showDialog<bool>(
      context: context,
      builder: (context) => AlertDialog(
        title: Text('重设“${account.loginName}”的口令'),
        content: TextField(
          controller: password,
          autofocus: true,
          obscureText: true,
          decoration: const InputDecoration(labelText: '新口令'),
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.of(context).pop(false),
            child: const Text('取消'),
          ),
          FilledButton(
            onPressed: () => Navigator.of(context).pop(true),
            child: const Text('重设'),
          ),
        ],
      ),
    );
    if (saved != true) return;
    if (password.text.isEmpty) return;
    await _patch(
      account,
      body: {'password': password.text},
      conflict: '口令不符合要求',
      failure: '口令没有重设',
    );
  }

  Future<void> _toggleEnabled(AccountItem account) async {
    await _patch(
      account,
      body: {'enabled': !account.enabled},
      conflict: '不能停用自己，也不能停用最后一名管理员',
      failure: account.enabled ? '账号没有停用' : '账号没有启用',
    );
  }

  Future<void> _patch(
    AccountItem account, {
    required Map<String, Object?> body,
    required String conflict,
    required String failure,
  }) async {
    setState(() {
      _busyId = account.id;
      _error = null;
      _notice = null;
    });
    try {
      final updated = await widget.api.patch('/accounts/${account.id}', body: body);
      if (updated['currentLoginInvalidated'] == true) {
        await widget.onUnauthorized();
        return;
      }
      await _load();
    } on MobileApiException catch (exception) {
      if (exception.expired) {
        await widget.onUnauthorized();
        return;
      }
      if (mounted) {
        setState(() => _error =
            exception.statusCode == 409 ? conflict : failure);
      }
    } catch (_) {
      if (mounted) setState(() => _error = '无法连接服务器，请稍后重试');
    } finally {
      if (mounted) setState(() => _busyId = null);
    }
  }

  @override
  Widget build(BuildContext context) => Scaffold(
        appBar: AppBar(
          title: const Text('账号管理'),
          actions: [
            IconButton(
              tooltip: '刷新',
              onPressed: _load,
              icon: const Icon(Icons.refresh),
            ),
          ],
        ),
        floatingActionButton: FloatingActionButton.extended(
          onPressed: _create,
          icon: const Icon(Icons.person_add_alt),
          label: const Text('新建账号'),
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
              for (final account in _accounts) _accountCard(account),
            ],
          ),
        ),
      );

  Widget _accountCard(AccountItem account) => Card(
        margin: const EdgeInsets.only(bottom: 12),
        child: Padding(
          padding: const EdgeInsets.all(12),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Row(
                children: [
                  Expanded(
                    child: Text(account.loginName,
                        style: Theme.of(context).textTheme.titleMedium),
                  ),
                  Chip(
                    label: Text(account.administrator ? '管理员账号' : '普通账号'),
                  ),
                  if (!account.enabled)
                    const Padding(
                      padding: EdgeInsets.only(left: 6),
                      child: Chip(label: Text('已停用')),
                    ),
                ],
              ),
              const SizedBox(height: 8),
              Wrap(
                spacing: 8,
                runSpacing: 4,
                children: [
                  OutlinedButton.icon(
                    onPressed: _busyId == account.id
                        ? null
                        : () => _change(account),
                    icon: const Icon(Icons.edit_outlined),
                    label: const Text('改登录名和类型'),
                  ),
                  OutlinedButton.icon(
                    onPressed: _busyId == account.id
                        ? null
                        : () => _resetPassword(account),
                    icon: const Icon(Icons.password_outlined),
                    label: const Text('重设口令'),
                  ),
                  TextButton.icon(
                    onPressed: _busyId == account.id
                        ? null
                        : () => _toggleEnabled(account),
                    icon: Icon(account.enabled
                        ? Icons.block
                        : Icons.check_circle_outline),
                    label: Text(account.enabled ? '停用' : '启用'),
                  ),
                ],
              ),
            ],
          ),
        ),
      );
}
