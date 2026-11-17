import 'package:material_ui/material_ui.dart';
import 'package:video_player/video_player.dart';

import 'library_file.dart';
import 'mobile_api.dart';

class VideoPlaybackPage extends StatefulWidget {
  const VideoPlaybackPage({
    required this.apiBaseUrl,
    required this.token,
    required this.file,
    required this.onUnauthorized,
    super.key,
  });

  final String apiBaseUrl;
  final String token;
  final LibraryFile file;
  final Future<void> Function() onUnauthorized;

  @override
  State<VideoPlaybackPage> createState() => _VideoPlaybackPageState();
}

class _VideoPlaybackPageState extends State<VideoPlaybackPage> {
  late final VideoPlayerController _controller;
  late final MobileApi _api =
      MobileApi(baseUrl: widget.apiBaseUrl, token: widget.token);
  String? _error;

  @override
  void initState() {
    super.initState();
    final baseUrl = widget.apiBaseUrl.replaceFirst(RegExp(r'/+$'), '');
    _controller = VideoPlayerController.networkUrl(
      Uri.parse('$baseUrl/files/${widget.file.id}/playback/index.m3u8'),
      httpHeaders: {'Authorization': 'Bearer ${widget.token}'},
    )..addListener(_onPlayerChanged);
    _initialize();
  }

  Future<void> _initialize() async {
    try {
      final status = await _api.get('/files/${widget.file.id}/playback/status');
      if (status['watchable'] != true) {
        if (mounted) setState(() => _error = '视频尚未转码完成');
        return;
      }
      await _controller.initialize();
    } on MobileApiException catch (exception) {
      if (exception.statusCode == 401) {
        await widget.onUnauthorized();
        return;
      }
      if (mounted) setState(() => _error = exception.message);
    } catch (_) {
      if (mounted) setState(() => _error = '视频加载失败，请稍后重试');
    }
  }

  void _onPlayerChanged() {
    if (!mounted) return;
    final value = _controller.value;
    if (value.hasError && _error == null) {
      setState(() => _error = '视频播放失败，请检查网络后重试');
    } else {
      setState(() {});
    }
  }

  @override
  void dispose() {
    _controller
      ..removeListener(_onPlayerChanged)
      ..dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final value = _controller.value;
    return Scaffold(
      appBar: AppBar(title: Text(widget.file.name)),
      body: Center(
        child: Padding(
          padding: const EdgeInsets.all(16),
          child: _error != null
              ? Column(
                  mainAxisSize: MainAxisSize.min,
                  children: [
                    const Icon(Icons.error_outline, size: 40),
                    const SizedBox(height: 12),
                    Text(_error!, textAlign: TextAlign.center),
                  ],
                )
              : !value.isInitialized
                  ? const CircularProgressIndicator()
                  : Column(
                      mainAxisSize: MainAxisSize.min,
                      children: [
                        AspectRatio(
                          aspectRatio: value.aspectRatio,
                          child: VideoPlayer(_controller),
                        ),
                        VideoProgressIndicator(
                          _controller,
                          allowScrubbing: true,
                          padding: const EdgeInsets.symmetric(vertical: 12),
                          colors: VideoProgressColors(
                            playedColor: Theme.of(context).colorScheme.primary,
                          ),
                        ),
                        Row(
                          mainAxisAlignment: MainAxisAlignment.center,
                          children: [
                            IconButton(
                              tooltip: value.isPlaying ? '暂停' : '播放',
                              iconSize: 44,
                              onPressed: () => value.isPlaying
                                  ? _controller.pause()
                                  : _controller.play(),
                              icon: Icon(value.isPlaying
                                  ? Icons.pause_circle_outline
                                  : Icons.play_circle_outline),
                            ),
                            Text(
                              '${_time(value.position)} / ${_time(value.duration)}',
                            ),
                          ],
                        ),
                        if (value.isBuffering) const LinearProgressIndicator(),
                      ],
                    ),
        ),
      ),
    );
  }

  String _time(Duration duration) {
    final seconds = duration.inSeconds;
    final minutes = seconds ~/ 60;
    return '$minutes:${(seconds % 60).toString().padLeft(2, '0')}';
  }
}
