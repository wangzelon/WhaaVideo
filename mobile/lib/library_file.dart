class LibraryFile {
  const LibraryFile({
    required this.id,
    required this.name,
    required this.previewable,
    required this.image,
    required this.text,
    required this.html,
    required this.watchable,
    required this.tags,
    this.videoStatus,
    this.transcodeError,
  });

  final String id;
  final String name;
  final bool previewable;
  final bool image;
  final bool text;
  final bool html;
  final bool watchable;
  final List<String> tags;
  final String? videoStatus;
  final String? transcodeError;

  factory LibraryFile.fromJson(Map<String, dynamic> json) => LibraryFile(
        id: json['id'] as String? ?? '',
        name: json['name'] as String? ?? '',
        previewable: json['previewable'] as bool? ?? false,
        image: json['image'] as bool? ?? false,
        text: json['text'] as bool? ?? false,
        html: json['html'] as bool? ?? false,
        watchable: json['watchable'] as bool? ?? false,
        tags: (json['tags'] as List<dynamic>? ?? []).cast<String>(),
        videoStatus: json['videoStatus'] as String?,
        transcodeError: json['transcodeError'] as String?,
      );

  bool get canPreview => previewable || image || text || html;

  bool get transcoding => videoStatus == 'PENDING';

  bool get transcodingFailed => videoStatus == 'FAILED';
}

class LibraryDirectory {
  const LibraryDirectory({required this.id, required this.name});

  final String id;
  final String name;

  factory LibraryDirectory.fromJson(Map<String, dynamic> json) =>
      LibraryDirectory(
        id: json['id'] as String? ?? '',
        name: json['name'] as String? ?? '',
      );
}

/// A directory chosen by the directory picker. The root directory is named
/// `root`, which is also what the HTTP interface expects when a file or source
/// is placed at the top level.
class DirectoryChoice {
  const DirectoryChoice({required this.id, required this.name});

  const DirectoryChoice.root()
      : id = 'root',
        name = '根目录';

  final String id;
  final String name;

  bool get isRoot => id == 'root';
}
