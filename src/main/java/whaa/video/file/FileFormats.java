package whaa.video.file;

import java.util.Locale;

public final class FileFormats {

    private FileFormats() {}

    public static String extensionOf(String name) {
        if (name == null) {
            return "";
        }
        int dot = name.lastIndexOf('.');
        return dot < 0 || dot == name.length() - 1 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    public static boolean officeDocument(String extension) {
        return switch (extension) {
            case "docx", "xlsx", "pptx" -> true;
            default -> false;
        };
    }

    public static boolean previewable(String extension) {
        return "pdf".equals(extension) || "txt".equals(extension) || officeDocument(extension);
    }

    /** Pictures the clients can show directly, without a document server. */
    public static boolean image(String extension) {
        return switch (extension) {
            case "jpg", "jpeg", "png", "gif", "webp", "bmp" -> true;
            default -> false;
        };
    }

    /** Plain text the clients show in their own text viewer. */
    public static boolean text(String extension) {
        return "txt".equals(extension);
    }

    /** A single HTML page the clients open directly in a sandboxed frame. */
    public static boolean html(String extension) {
        return "html".equals(extension) || "htm".equals(extension);
    }

    public static boolean video(String extension) {
        return switch (extension) {
            case "mp4",
                    "m4v",
                    "mov",
                    "mkv",
                    "webm",
                    "avi",
                    "flv",
                    "f4v",
                    "wmv",
                    "asf",
                    "mpg",
                    "mpeg",
                    "vob",
                    "3gp",
                    "3g2",
                    "ogv",
                    "rm",
                    "rmvb",
                    "ts",
                    "m2ts" -> true;
            default -> false;
        };
    }

    public static String mimeType(String extension) {
        return switch (extension) {
            case "pdf" -> "application/pdf";
            case "txt" -> "text/plain";
            case "html", "htm" -> "text/html";
            case "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
            case "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
            case "pptx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation";
            case "jpg", "jpeg" -> "image/jpeg";
            case "png" -> "image/png";
            case "gif" -> "image/gif";
            case "webp" -> "image/webp";
            case "bmp" -> "image/bmp";
            default -> "application/octet-stream";
        };
    }
}
