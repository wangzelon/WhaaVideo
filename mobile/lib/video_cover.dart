import 'package:material_ui/material_ui.dart';
import 'package:video_player/video_player.dart';

/// Cover for a watchable video: server poster first, then the first decoded
/// HLS frame if the poster is missing.
class VideoCover extends StatefulWidget {
  const VideoCover({
    required this.fileId,
    required this.apiBaseUrl,
    required this.token,
    required this.placeholder,
    super.key,
  });

  final String fileId;
  final String apiBaseUrl;
  final String token;
  final Widget placeholder;

  @override
  State<VideoCover> createState() => _VideoCoverState();
}

class _VideoCoverState extends State<VideoCover> {
  VideoPlayerController? _controller;
  bool _posterFailed = false;
  bool _frameFailed = false;
  bool _startingFrame = false;

  String get _base => widget.apiBaseUrl.replaceFirst(RegExp(r'/+$'), '');

  String get _posterUrl => '$_base/files/${widget.fileId}/playback/poster.jpg';

  String get _playbackUrl =>
      '$_base/files/${widget.fileId}/playback/index.m3u8';

  @override
  void dispose() {
    _controller?.dispose();
    super.dispose();
  }

  Future<void> _loadFirstFrame() async {
    if (_startingFrame || _controller != null || _frameFailed) return;
    _startingFrame = true;
    final controller = VideoPlayerController.networkUrl(
      Uri.parse(_playbackUrl),
      httpHeaders: {'Authorization': 'Bearer ${widget.token}'},
    );
    try {
      await controller.initialize();
      await controller.pause();
      await controller.seekTo(Duration.zero);
      if (!mounted) {
        await controller.dispose();
        return;
      }
      setState(() => _controller = controller);
    } catch (_) {
      await controller.dispose();
      if (mounted) setState(() => _frameFailed = true);
    } finally {
      _startingFrame = false;
    }
  }

  @override
  Widget build(BuildContext context) {
    if (_frameFailed) return widget.placeholder;

    final controller = _controller;
    if (controller != null && controller.value.isInitialized) {
      return FittedBox(
        fit: BoxFit.cover,
        clipBehavior: Clip.hardEdge,
        child: SizedBox(
          width: controller.value.size.width,
          height: controller.value.size.height,
          child: VideoPlayer(controller),
        ),
      );
    }

    if (_posterFailed) {
      if (!_startingFrame) {
        WidgetsBinding.instance.addPostFrameCallback((_) => _loadFirstFrame());
      }
      return ColoredBox(
        color: Theme.of(context).colorScheme.surfaceContainerHigh,
        child: const Center(
          child: SizedBox(
            width: 24,
            height: 24,
            child: CircularProgressIndicator(strokeWidth: 2),
          ),
        ),
      );
    }

    return Image.network(
      _posterUrl,
      headers: {'Authorization': 'Bearer ${widget.token}'},
      fit: BoxFit.cover,
      loadingBuilder: (context, child, progress) => progress == null
          ? child
          : ColoredBox(
              color: Theme.of(context).colorScheme.surfaceContainerHigh,
              child: const Center(
                child: SizedBox(
                  width: 24,
                  height: 24,
                  child: CircularProgressIndicator(strokeWidth: 2),
                ),
              ),
            ),
      errorBuilder: (context, error, stackTrace) {
        WidgetsBinding.instance.addPostFrameCallback((_) {
          if (mounted && !_posterFailed) {
            setState(() => _posterFailed = true);
          }
        });
        return widget.placeholder;
      },
    );
  }
}
