import 'package:flutter_test/flutter_test.dart';
import 'package:whaa_video_mobile/server_address.dart';

void main() {
  group('ServerAddress', () {
    test('读出 IP 和端口，并原样拼回去', () {
      final address = ServerAddress.fromUrl('http://192.168.1.10:8080');

      expect(address.scheme, 'http');
      expect(address.host, '192.168.1.10');
      expect(address.port, 8080);
      expect(address.baseUrl, 'http://192.168.1.10:8080');
    });

    test('没有端口时不留冒号', () {
      final address = ServerAddress.fromUrl('https://whaa.example.com');

      expect(address.scheme, 'https');
      expect(address.port, isNull);
      expect(address.baseUrl, 'https://whaa.example.com');
    });

    test('地址读不出来时退回内置的默认地址', () {
      final address = ServerAddress.fromUrl('');

      expect(address.baseUrl, ServerAddress.fromUrl(defaultApiBaseUrl).baseUrl);
      expect(address.host, isNotEmpty);
    });

    test('协议只留 http 和 https', () {
      expect(ServerAddress.fromUrl('ftp://192.168.1.10').scheme, 'http');
    });

    test('覆盖到路径的地址只取主机和端口', () {
      final address = ServerAddress.fromUrl('http://192.168.1.10:8080/home?x=1');

      expect(address.host, '192.168.1.10');
      expect(address.port, 8080);
      expect(address.baseUrl, 'http://192.168.1.10:8080');
    });
  });

  group('ServerAddress.validateHost', () {
    test('IP 和域名都接受', () {
      expect(ServerAddress.validateHost('192.168.1.10'), isNull);
      expect(ServerAddress.validateHost('whaa.example.com'), isNull);
      expect(ServerAddress.validateHost(' 10.0.2.2 '), isNull);
    });

    test('空地址、带协议、带路径、带端口的写法都被指出', () {
      expect(ServerAddress.validateHost(''), isNotNull);
      expect(ServerAddress.validateHost('http://192.168.1.10'), isNotNull);
      expect(ServerAddress.validateHost('192.168.1.10/api'), isNotNull);
      expect(ServerAddress.validateHost('192.168.1.10:8080'), '端口请填在下面的端口里');
      expect(ServerAddress.validateHost('192.168.1.10 8080'), isNotNull);
    });
  });

  group('ServerAddress.validatePort', () {
    test('留空表示用协议默认端口', () {
      expect(ServerAddress.validatePort(''), isNull);
    });

    test('常见端口通过，越界和非数字被拒绝', () {
      expect(ServerAddress.validatePort('8080'), isNull);
      expect(ServerAddress.validatePort(' 9090 '), isNull);
      expect(ServerAddress.validatePort('1'), isNull);
      expect(ServerAddress.validatePort('65535'), isNull);
      expect(ServerAddress.validatePort('0'), isNotNull);
      expect(ServerAddress.validatePort('65536'), isNotNull);
      expect(ServerAddress.validatePort('abc'), isNotNull);
    });
  });
}
