import 'package:material_ui/material_ui.dart';

/// Profile tab: shows the login name, server settings entry, and logout.
class MyPage extends StatelessWidget {
  const MyPage({
    required this.loginName,
    required this.baseUrl,
    required this.accountKind,
    required this.onOpenServerSettings,
    required this.onLogout,
    super.key,
  });

  final String loginName;
  final String baseUrl;
  final String accountKind;
  final VoidCallback onOpenServerSettings;
  final Future<void> Function() onLogout;

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    final kindLabel =
        accountKind == 'ADMINISTRATOR' ? '管理员账号' : '普通账号';
    return Scaffold(
      appBar: AppBar(title: const Text('我的')),
      body: ListView(
        padding: const EdgeInsets.fromLTRB(16, 24, 16, 24),
        children: [
          Center(
            child: CircleAvatar(
              radius: 36,
              backgroundColor: scheme.primaryContainer,
              child: Icon(
                Icons.person_outline,
                size: 40,
                color: scheme.onPrimaryContainer,
              ),
            ),
          ),
          const SizedBox(height: 16),
          Text(
            loginName.isEmpty ? '未记录登录名' : loginName,
            textAlign: TextAlign.center,
            style: Theme.of(context).textTheme.headlineSmall,
          ),
          const SizedBox(height: 4),
          Text(
            kindLabel,
            textAlign: TextAlign.center,
            style: Theme.of(context).textTheme.bodyMedium?.copyWith(
                  color: scheme.onSurfaceVariant,
                ),
          ),
          const SizedBox(height: 32),
          ListTile(
            leading: const Icon(Icons.dns_outlined),
            title: const Text('服务器设置'),
            subtitle: Text(
              baseUrl,
              maxLines: 1,
              overflow: TextOverflow.ellipsis,
            ),
            trailing: const Icon(Icons.chevron_right),
            onTap: onOpenServerSettings,
          ),
          const Divider(),
          ListTile(
            leading: Icon(Icons.logout, color: scheme.error),
            title: Text('退出登录', style: TextStyle(color: scheme.error)),
            onTap: () => onLogout(),
          ),
        ],
      ),
    );
  }
}
