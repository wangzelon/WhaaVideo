import 'package:material_ui/material_ui.dart';

import 'html_preview_page.dart';
import 'image_preview_page.dart';
import 'library_file.dart';
import 'office_preview_page.dart';
import 'text_preview_page.dart';
import 'video_playback_page.dart';

/// Opens a library file with the best available viewer for its type.
Future<void> openLibraryFile(
  BuildContext context, {
  required LibraryFile file,
  required String apiBaseUrl,
  required String token,
  required Future<void> Function() onUnauthorized,
}) async {
  if (file.canPreview) {
    final Widget page = file.image
        ? ImagePreviewPage(
            apiBaseUrl: apiBaseUrl,
            token: token,
            file: file,
          )
        : file.html
            ? HtmlPreviewPage(
                apiBaseUrl: apiBaseUrl,
                token: token,
                file: file,
                onUnauthorized: onUnauthorized,
              )
            : file.text
                ? TextPreviewPage(
                    apiBaseUrl: apiBaseUrl,
                    token: token,
                    file: file,
                    onUnauthorized: onUnauthorized,
                  )
                : OfficePreviewPage(
                    apiBaseUrl: apiBaseUrl,
                    token: token,
                    file: file,
                    onUnauthorized: onUnauthorized,
                  );
    await Navigator.of(context).push<void>(
      MaterialPageRoute<void>(builder: (_) => page),
    );
    return;
  }
  if (file.watchable) {
    await Navigator.of(context).push<void>(MaterialPageRoute<void>(
      builder: (_) => VideoPlaybackPage(
        apiBaseUrl: apiBaseUrl,
        token: token,
        file: file,
        onUnauthorized: onUnauthorized,
      ),
    ));
    return;
  }
  if (!context.mounted) return;
  ScaffoldMessenger.of(context)
    ..hideCurrentSnackBar()
    ..showSnackBar(SnackBar(content: Text('“${file.name}”暂不能打开')));
}
