import 'package:flutter/services.dart';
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
  static const _speeds = <double>[0.5, 0.75, 1.0, 1.25, 1.5, 2.0];

  late final VideoPlayerController _controller;
  late final MobileApi _api =
      MobileApi(baseUrl: widget.apiBaseUrl, token: widget.token);
  String? _error;
  bool _fullscreen = false;
  bool _controlsVisible = true;
  double _speed = 1.0;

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
      await _controller.setPlaybackSpeed(_speed);
      // Start playback immediately so the platform player fills the forward
      // buffer at network speed instead of waiting for a manual tap.
      await _controller.play();
      if (mounted) setState(() {});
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

  double get _bufferedFraction {
    final value = _controller.value;
    if (!value.isInitialized || value.duration.inMilliseconds <= 0) {
      return 0;
    }
    if (value.buffered.isEmpty) return 0;
    return (value.buffered.last.end.inMilliseconds / value.duration.inMilliseconds)
        .clamp(0.0, 1.0);
  }

  String get _bufferLabel {
    final percent = (_bufferedFraction * 100).clamp(0, 100).toStringAsFixed(0);
    if (!_controller.value.isInitialized) return '正在加载 $percent%';
    if (_controller.value.isBuffering) return '缓冲中 $percent%';
    return '已缓冲 $percent%';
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

  Future<void> _setSpeed(double speed) async {
    _speed = speed;
    await _controller.setPlaybackSpeed(speed);
    if (mounted) setState(() {});
  }

  Future<void> _pickSpeed() async {
    final chosen = await showModalBottomSheet<double>(
      context: context,
      builder: (sheetContext) => SafeArea(
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            const ListTile(title: Text('播放倍速')),
            for (final speed in _speeds)
              ListTile(
                title: Text(_speedLabel(speed)),
                trailing: speed == _speed
                    ? Icon(Icons.check,
                        color: Theme.of(context).colorScheme.primary)
                    : null,
                onTap: () => Navigator.of(sheetContext).pop(speed),
              ),
          ],
        ),
      ),
    );
    if (chosen != null) await _setSpeed(chosen);
  }

  bool get _landscapeVideo {
    if (!_controller.value.isInitialized) return true;
    final ratio = _controller.value.aspectRatio;
    return ratio > 1.05;
  }

  Future<void> _toggleFullscreen() async {
    final next = !_fullscreen;
    setState(() {
      _fullscreen = next;
      _controlsVisible = true;
    });
    if (next) {
      await SystemChrome.setEnabledSystemUIMode(SystemUiMode.immersiveSticky);
      // Landscape videos lock to landscape; portrait videos stay upright.
      if (_landscapeVideo) {
        await SystemChrome.setPreferredOrientations(const [
          DeviceOrientation.landscapeLeft,
          DeviceOrientation.landscapeRight,
        ]);
      } else {
        await SystemChrome.setPreferredOrientations(const [
          DeviceOrientation.portraitUp,
        ]);
      }
    } else {
      await _restoreSystemUi();
    }
  }

  Future<void> _restoreSystemUi() async {
    await SystemChrome.setEnabledSystemUIMode(SystemUiMode.edgeToEdge);
    await SystemChrome.setPreferredOrientations(const [
      DeviceOrientation.portraitUp,
    ]);
  }

  void _togglePlay() {
    if (_controller.value.isPlaying) {
      _controller.pause();
    } else {
      _controller.play();
    }
  }

  void _toggleControls() {
    if (!_fullscreen) return;
    setState(() => _controlsVisible = !_controlsVisible);
  }

  @override
  void dispose() {
    _controller
      ..removeListener(_onPlayerChanged)
      ..dispose();
    // Fire-and-forget restore; dispose cannot await.
    SystemChrome.setEnabledSystemUIMode(SystemUiMode.edgeToEdge);
    SystemChrome.setPreferredOrientations(const [
      DeviceOrientation.portraitUp,
    ]);
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final value = _controller.value;
    final ready = _error == null && value.isInitialized;

    final player = _fullscreen && ready
        ? Scaffold(
            backgroundColor: Colors.black,
            body: GestureDetector(
              behavior: HitTestBehavior.opaque,
              onTap: _toggleControls,
              child: Stack(
                fit: StackFit.expand,
                children: [
                  Center(
                    child: AspectRatio(
                      aspectRatio:
                          value.aspectRatio == 0 ? 16 / 9 : value.aspectRatio,
                      child: VideoPlayer(_controller),
                    ),
                  ),
                  if (_controlsVisible) _fullscreenChrome(value),
                ],
              ),
            ),
          )
        : Scaffold(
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
                        ? AspectRatio(
                            aspectRatio: 16 / 9,
                            child: Stack(
                              fit: StackFit.expand,
                              children: [
                                _posterCover(),
                                const ColoredBox(color: Color(0x66000000)),
                                Center(
                                  child: Padding(
                                    padding: const EdgeInsets.symmetric(
                                      horizontal: 24,
                                    ),
                                    child: Column(
                                      mainAxisSize: MainAxisSize.min,
                                      children: [
                                        LinearProgressIndicator(
                                          value: _bufferedFraction > 0
                                              ? _bufferedFraction
                                              : null,
                                          minHeight: 6,
                                          borderRadius:
                                              BorderRadius.circular(999),
                                        ),
                                        const SizedBox(height: 12),
                                        Text(
                                          _bufferLabel,
                                          style: const TextStyle(
                                            color: Colors.white,
                                            fontWeight: FontWeight.w600,
                                          ),
                                        ),
                                      ],
                                    ),
                                  ),
                                ),
                              ],
                            ),
                          )
                        : Column(
                            mainAxisSize: MainAxisSize.min,
                            children: [
                              AspectRatio(
                                aspectRatio: value.aspectRatio,
                                child: Stack(
                                  fit: StackFit.expand,
                                  children: [
                                    VideoPlayer(_controller),
                                    if (value.isBuffering)
                                      Align(
                                        alignment: Alignment.bottomCenter,
                                        child: Padding(
                                          padding: const EdgeInsets.fromLTRB(
                                            16,
                                            0,
                                            16,
                                            12,
                                          ),
                                          child: Column(
                                            mainAxisSize: MainAxisSize.min,
                                            children: [
                                              LinearProgressIndicator(
                                                value: _bufferedFraction > 0
                                                    ? _bufferedFraction
                                                    : null,
                                                minHeight: 5,
                                                borderRadius:
                                                    BorderRadius.circular(999),
                                              ),
                                              const SizedBox(height: 6),
                                              Text(
                                                _bufferLabel,
                                                style: const TextStyle(
                                                  color: Colors.white,
                                                  fontSize: 12,
                                                  fontWeight: FontWeight.w600,
                                                  shadows: [
                                                    Shadow(
                                                      blurRadius: 4,
                                                      color: Colors.black54,
                                                    ),
                                                  ],
                                                ),
                                              ),
                                            ],
                                          ),
                                        ),
                                      ),
                                  ],
                                ),
                              ),
                              _controls(value, dark: false),
                            ],
                          ),
              ),
            ),
          );

    return PopScope(
      canPop: !_fullscreen,
      onPopInvokedWithResult: (didPop, result) {
        if (!didPop && _fullscreen) {
          _toggleFullscreen();
        }
      },
      child: player,
    );
  }

  Widget _fullscreenChrome(VideoPlayerValue value) => Positioned.fill(
        child: DecoratedBox(
          decoration: const BoxDecoration(
            gradient: LinearGradient(
              begin: Alignment.topCenter,
              end: Alignment.bottomCenter,
              colors: [
                Color(0x66000000),
                Color(0x00000000),
                Color(0x00000000),
                Color(0x99000000),
              ],
              stops: [0, 0.25, 0.65, 1],
            ),
          ),
          child: SafeArea(
            child: Column(
              children: [
                Row(
                  children: [
                    IconButton(
                      tooltip: '退出全屏',
                      color: Colors.white,
                      onPressed: _toggleFullscreen,
                      icon: const Icon(Icons.arrow_back),
                    ),
                    Expanded(
                      child: Text(
                        widget.file.name,
                        maxLines: 1,
                        overflow: TextOverflow.ellipsis,
                        style: const TextStyle(color: Colors.white, fontSize: 16),
                      ),
                    ),
                  ],
                ),
                const Spacer(),
                _controls(value, dark: true),
              ],
            ),
          ),
        ),
      );

  Widget _controls(VideoPlayerValue value, {required bool dark}) {
    final iconColor = dark ? Colors.white : null;
    final textStyle = dark ? const TextStyle(color: Colors.white) : null;
    return Column(
      mainAxisSize: MainAxisSize.min,
      children: [
        VideoProgressIndicator(
          _controller,
          allowScrubbing: true,
          padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 8),
          colors: VideoProgressColors(
            playedColor: Theme.of(context).colorScheme.primary,
            bufferedColor: dark
                ? Colors.white24
                : Theme.of(context).colorScheme.primary.withValues(alpha: 0.3),
            backgroundColor: dark ? Colors.white12 : Colors.black12,
          ),
        ),
        Padding(
          padding: const EdgeInsets.fromLTRB(4, 0, 4, 8),
          child: Row(
            children: [
              IconButton(
                tooltip: value.isPlaying ? '暂停' : '播放',
                color: iconColor,
                iconSize: 36,
                onPressed: _togglePlay,
                icon: Icon(
                  value.isPlaying
                      ? Icons.pause_circle_outline
                      : Icons.play_circle_outline,
                ),
              ),
              Text(
                '${_time(value.position)} / ${_time(value.duration)}',
                style: textStyle,
              ),
              const Spacer(),
              TextButton(
                onPressed: _pickSpeed,
                child: Text(
                  _speedLabel(_speed),
                  style: textStyle?.copyWith(fontWeight: FontWeight.w600) ??
                      const TextStyle(fontWeight: FontWeight.w600),
                ),
              ),
              IconButton(
                tooltip: _fullscreen ? '退出全屏' : '全屏',
                color: iconColor,
                onPressed: _toggleFullscreen,
                icon: Icon(
                  _fullscreen ? Icons.fullscreen_exit : Icons.fullscreen,
                ),
              ),
            ],
          ),
        ),
        if (value.isBuffering)
          Padding(
            padding: const EdgeInsets.fromLTRB(12, 0, 12, 8),
            child: Column(
              children: [
                LinearProgressIndicator(
                  value: _bufferedFraction > 0 ? _bufferedFraction : null,
                  color: dark ? Colors.white : null,
                  backgroundColor: dark ? Colors.white24 : null,
                  minHeight: 4,
                ),
                const SizedBox(height: 4),
                Align(
                  alignment: Alignment.centerLeft,
                  child: Text(
                    _bufferLabel,
                    style: textStyle?.copyWith(fontSize: 12) ??
                        const TextStyle(fontSize: 12),
                  ),
                ),
              ],
            ),
          ),
      ],
    );
  }

  Widget _posterCover() {
    final base = widget.apiBaseUrl.replaceFirst(RegExp(r'/+$'), '');
    return Image.network(
      '$base/files/${widget.file.id}/playback/poster.jpg',
      headers: {'Authorization': 'Bearer ${widget.token}'},
      fit: BoxFit.cover,
      errorBuilder: (context, error, stackTrace) => const ColoredBox(
        color: Colors.black12,
        child: Center(child: Icon(Icons.movie_outlined, size: 48)),
      ),
    );
  }

  String _speedLabel(double speed) =>
      speed == 1.0 ? '1x' : '${speed.toString().replaceAll(RegExp(r'\.0$'), '')}x';

  String _time(Duration duration) {
    final total = duration.inSeconds;
    final hours = total ~/ 3600;
    final minutes = (total % 3600) ~/ 60;
    final seconds = (total % 60).toString().padLeft(2, '0');
    if (hours > 0) {
      return '$hours:${minutes.toString().padLeft(2, '0')}:$seconds';
    }
    return '$minutes:$seconds';
  }
}
