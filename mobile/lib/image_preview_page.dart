import 'package:material_ui/material_ui.dart';

import 'library_file.dart';

/// Shows a picture from the library. The bytes come from the API with the
/// login attached, so the phone can zoom in without downloading the original.
class ImagePreviewPage extends StatelessWidget {
  const ImagePreviewPage({
    required this.apiBaseUrl,
    required this.token,
    required this.file,
    super.key,
  });

  final String apiBaseUrl;
  final String token;
  final LibraryFile file;

  @override
  Widget build(BuildContext context) {
    final base = apiBaseUrl.replaceFirst(RegExp(r'/+$'), '');
    return Scaffold(
      appBar: AppBar(title: Text(file.name)),
      backgroundColor: Colors.black,
      body: Center(
        child: InteractiveViewer(
          minScale: 0.5,
          maxScale: 4,
          child: Image.network(
            '$base/files/${file.id}/inline',
            headers: {'Authorization': 'Bearer $token'},
            fit: BoxFit.contain,
            loadingBuilder: (context, child, progress) => progress == null
                ? child
                : const Padding(
                    padding: EdgeInsets.all(24),
                    child: CircularProgressIndicator(),
                  ),
            errorBuilder: (context, error, stackTrace) => const Padding(
              padding: EdgeInsets.all(24),
              child: Text('图片没有加载', style: TextStyle(color: Colors.white)),
            ),
          ),
        ),
      ),
    );
  }
}
