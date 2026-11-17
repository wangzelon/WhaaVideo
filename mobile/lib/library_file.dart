class LibraryFile {
  const LibraryFile({
    required this.id,
    required this.name,
    required this.previewable,
    required this.watchable,
    required this.tags,
    this.videoStatus,
  });

  final String id;
  final String name;
  final bool previewable;
  final bool watchable;
  final List<String> tags;
  final String? videoStatus;

  factory LibraryFile.fromJson(Map<String, dynamic> json) => LibraryFile(
        id: json['id'] as String? ?? '',
        name: json['name'] as String? ?? '',
        previewable: json['previewable'] as bool? ?? false,
        watchable: json['watchable'] as bool? ?? false,
        tags: (json['tags'] as List<dynamic>? ?? []).cast<String>(),
        videoStatus: json['videoStatus'] as String?,
      );
}
