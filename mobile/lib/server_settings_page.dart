import 'package:material_ui/material_ui.dart';

import 'app_storage.dart';
import 'mobile_api.dart';
import 'server_address.dart';

/// Lets the user point the phone at another server by typing its IP (or name)
/// and port. The chosen address is kept on the phone and used by every request
/// until it is changed again.
class ServerSettingsPage extends StatefulWidget {
  const ServerSettingsPage({required this.currentBaseUrl, super.key});

  final String currentBaseUrl;

  @override
  State<ServerSettingsPage> createState() => _ServerSettingsPageState();
}

class _ServerSettingsPageState extends State<ServerSettingsPage> {
  late String _scheme;
  late final TextEditingController _host;
  late final TextEditingController _port;
  String? _error;
  String? _probeResult;
  bool _saving = false;
  bool _probing = false;

  @override
  void initState() {
    super.initState();
    final address = ServerAddress.fromUrl(widget.currentBaseUrl);
    _scheme = address.scheme;
    _host = TextEditingController(text: address.host);
    _port = TextEditingController(text: address.port?.toString() ?? '');
  }

  @override
  void dispose() {
    _host.dispose();
    _port.dispose();
    super.dispose();
  }

  String get _preview {
    final host = _host.text.trim();
    return ServerAddress(
      scheme: _scheme,
      host: host.isEmpty ? '地址' : host,
      port: int.tryParse(_port.text.trim()),
    ).baseUrl;
  }

  Future<void> _probe() async {
    final host = _host.text.trim();
    final hostError = ServerAddress.validateHost(host);
    final portError = ServerAddress.validatePort(_port.text);
    if (hostError != null || portError != null) {
      setState(() {
        _error = hostError ?? portError;
        _probeResult = null;
      });
      return;
    }
    setState(() {
      _probing = true;
      _error = null;
      _probeResult = null;
    });
    final address = ServerAddress(
      scheme: _scheme,
      host: host,
      port: int.tryParse(_port.text.trim()),
    );
    final problem = await MobileApi.probe(address.baseUrl);
    if (mounted) {
      setState(() {
        _probing = false;
        _probeResult = problem ?? '服务器有回应，可以保存';
      });
    }
  }

  Future<void> _save() async {
    final host = _host.text.trim();
    final hostError = ServerAddress.validateHost(host);
    if (hostError != null) {
      setState(() => _error = hostError);
      return;
    }
    final portError = ServerAddress.validatePort(_port.text);
    if (portError != null) {
      setState(() => _error = portError);
      return;
    }
    final address = ServerAddress(
      scheme: _scheme,
      host: host,
      port: int.tryParse(_port.text.trim()),
    );
    setState(() {
      _saving = true;
      _error = null;
    });
    try {
      await saveServerBaseUrl(address.baseUrl);
      if (mounted) Navigator.of(context).pop(address.baseUrl);
    } catch (_) {
      if (mounted) {
        setState(() {
          _saving = false;
          _error = '设置没有保存，请再试一次';
        });
      }
    }
  }

  Future<void> _reset() async {
    await clearServerBaseUrl();
    if (mounted) Navigator.of(context).pop(defaultApiBaseUrl);
  }

  @override
  Widget build(BuildContext context) => Scaffold(
        appBar: AppBar(title: const Text('服务器设置')),
        body: ListView(
          padding: const EdgeInsets.all(16),
          children: [
            ListTile(
              contentPadding: EdgeInsets.zero,
              leading: const Icon(Icons.dns_outlined),
              title: const Text('当前地址'),
              subtitle: Text(widget.currentBaseUrl),
            ),
            const SizedBox(height: 8),
            DropdownButtonFormField<String>(
              initialValue: _scheme,
              decoration: const InputDecoration(
                labelText: '协议',
                border: OutlineInputBorder(),
              ),
              items: const [
                DropdownMenuItem(value: 'http', child: Text('HTTP')),
                DropdownMenuItem(value: 'https', child: Text('HTTPS')),
              ],
              onChanged: (value) => setState(() => _scheme = value ?? 'http'),
            ),
            const SizedBox(height: 16),
            TextField(
              controller: _host,
              autofocus: true,
              keyboardType: TextInputType.url,
              textInputAction: TextInputAction.next,
              decoration: const InputDecoration(
                labelText: '服务器地址（IP 或域名）',
                hintText: '例如 192.168.1.10',
                border: OutlineInputBorder(),
              ),
              onChanged: (_) => setState(() {
                _error = null;
                _probeResult = null;
              }),
            ),
            const SizedBox(height: 16),
            TextField(
              controller: _port,
              keyboardType: TextInputType.number,
              textInputAction: TextInputAction.done,
              decoration: const InputDecoration(
                labelText: '端口',
                hintText: '例如 8080',
                border: OutlineInputBorder(),
              ),
              onChanged: (_) => setState(() {
                _error = null;
                _probeResult = null;
              }),
            ),
            const SizedBox(height: 12),
            Text('将使用：$_preview',
                style: Theme.of(context).textTheme.bodyMedium),
            if (_error != null)
              Padding(
                padding: const EdgeInsets.only(top: 12),
                child: Text(
                  _error!,
                  style: TextStyle(color: Theme.of(context).colorScheme.error),
                ),
              ),
            if (_probeResult != null)
              Padding(
                padding: const EdgeInsets.only(top: 12),
                child: Text(_probeResult!),
              ),
            const SizedBox(height: 20),
            FilledButton(
              onPressed: _saving ? null : _save,
              child: _saving
                  ? const SizedBox(
                      width: 18,
                      height: 18,
                      child: CircularProgressIndicator(strokeWidth: 2),
                    )
                  : const Text('保存'),
            ),
            const SizedBox(height: 8),
            OutlinedButton(
              onPressed: _probing ? null : _probe,
              child: _probing
                  ? const SizedBox(
                      width: 18,
                      height: 18,
                      child: CircularProgressIndicator(strokeWidth: 2),
                    )
                  : const Text('测试连接'),
            ),
            const SizedBox(height: 8),
            TextButton(
              onPressed: _reset,
              child: Text('恢复默认（$defaultApiBaseUrl）'),
            ),
            const Padding(
              padding: EdgeInsets.only(top: 12),
              child: Text('改到另一台服务器后，原来的登录会结束，需要用那台服务器上的账号重新登录。'),
            ),
          ],
        ),
      );
}
