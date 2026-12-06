import 'package:material_ui/material_ui.dart';

import 'library_file.dart';
import 'video_cover.dart';

/// A Xiaohongshu-style card: cover on top, file name as the title underneath.
class FileCard extends StatelessWidget {
  const FileCard({
    required this.file,
    required this.apiBaseUrl,
    required this.token,
    required this.onTap,
    super.key,
  });

  final LibraryFile file;
  final String apiBaseUrl;
  final String token;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    final status = switch (file.videoStatus) {
      'PENDING' => '转码中',
      'FAILED' => '转码失败',
      _ => null,
    };
    final subtitle = [
      if (file.tags.isNotEmpty) file.tags.join(' · '),
      if (status != null) status,
    ].join('  ·  ');

    return Card(
      clipBehavior: Clip.antiAlias,
      elevation: 0,
      color: scheme.surfaceContainerLowest,
      shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(12)),
      child: InkWell(
        onTap: onTap,
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            AspectRatio(
              aspectRatio: 3 / 4,
              child: _cover(scheme),
            ),
            Padding(
              padding: const EdgeInsets.fromLTRB(10, 8, 10, 10),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(
                    file.name,
                    maxLines: 2,
                    overflow: TextOverflow.ellipsis,
                    style: Theme.of(context).textTheme.titleSmall?.copyWith(
                          fontWeight: FontWeight.w600,
                          height: 1.25,
                        ),
                  ),
                  if (subtitle.isNotEmpty) ...[
                    const SizedBox(height: 4),
                    Text(
                      subtitle,
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: Theme.of(context).textTheme.bodySmall?.copyWith(
                            color: scheme.onSurfaceVariant,
                          ),
                    ),
                  ],
                ],
              ),
            ),
          ],
        ),
      ),
    );
  }

  Widget _cover(ColorScheme scheme) {
    final base = apiBaseUrl.replaceFirst(RegExp(r'/+$'), '');
    if (file.image) {
      return _networkCover(
        scheme,
        '$base/files/${file.id}/inline',
        fallbackIcon: Icons.broken_image_outlined,
      );
    }
    if (file.watchable) {
      return Stack(
        fit: StackFit.expand,
        children: [
          VideoCover(
            fileId: file.id,
            apiBaseUrl: apiBaseUrl,
            token: token,
            placeholder: _placeholder(scheme, Icons.play_circle_outline),
          ),
          Align(
            alignment: Alignment.bottomRight,
            child: Padding(
              padding: const EdgeInsets.all(8),
              child: DecoratedBox(
                decoration: BoxDecoration(
                  color: Colors.black54,
                  borderRadius: BorderRadius.circular(12),
                ),
                child: const Padding(
                  padding: EdgeInsets.all(4),
                  child: Icon(Icons.play_arrow, color: Colors.white, size: 18),
                ),
              ),
            ),
          ),
        ],
      );
    }
    if (file.videoStatus != null) {
      return _placeholder(scheme, Icons.play_circle_outline);
    }
    if (file.previewable) {
      return _placeholder(scheme, Icons.description_outlined);
    }
    if (file.text) {
      return _placeholder(scheme, Icons.article_outlined);
    }
    if (file.html) {
      return _placeholder(scheme, Icons.html);
    }
    return _placeholder(scheme, Icons.insert_drive_file_outlined);
  }

  Widget _networkCover(
    ColorScheme scheme,
    String url, {
    required IconData fallbackIcon,
  }) =>
      Image.network(
        url,
        headers: {'Authorization': 'Bearer $token'},
        fit: BoxFit.cover,
        loadingBuilder: (context, child, progress) => progress == null
            ? child
            : ColoredBox(
                color: scheme.surfaceContainerHigh,
                child: const Center(
                  child: SizedBox(
                    width: 24,
                    height: 24,
                    child: CircularProgressIndicator(strokeWidth: 2),
                  ),
                ),
              ),
        errorBuilder: (context, error, stackTrace) =>
            _placeholder(scheme, fallbackIcon),
      );

  Widget _placeholder(ColorScheme scheme, IconData icon) => ColoredBox(
        color: scheme.primaryContainer,
        child: Center(
          child: Icon(icon, size: 40, color: scheme.onPrimaryContainer),
        ),
      );
}

/// Splits [files] into two columns for a simple waterflow layout.
class FileWaterfall extends StatelessWidget {
  const FileWaterfall({
    required this.files,
    required this.apiBaseUrl,
    required this.token,
    required this.onOpen,
    super.key,
  });

  final List<LibraryFile> files;
  final String apiBaseUrl;
  final String token;
  final void Function(LibraryFile file) onOpen;

  @override
  Widget build(BuildContext context) {
    final left = <LibraryFile>[];
    final right = <LibraryFile>[];
    for (var i = 0; i < files.length; i++) {
      (i.isEven ? left : right).add(files[i]);
    }
    return Row(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Expanded(child: _column(left)),
        const SizedBox(width: 8),
        Expanded(child: _column(right)),
      ],
    );
  }

  Widget _column(List<LibraryFile> column) => Column(
        children: [
          for (final file in column)
            Padding(
              padding: const EdgeInsets.only(bottom: 8),
              child: FileCard(
                file: file,
                apiBaseUrl: apiBaseUrl,
                token: token,
                onTap: () => onOpen(file),
              ),
            ),
        ],
      );
}
