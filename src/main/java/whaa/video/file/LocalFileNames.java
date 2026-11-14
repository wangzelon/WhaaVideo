package whaa.video.file;

public final class LocalFileNames {

    private LocalFileNames() {}

    public static String from(String original) {
        if (original == null) {
            return "";
        }
        int slash = Math.max(original.lastIndexOf('/'), original.lastIndexOf('\\'));
        String name = slash >= 0 ? original.substring(slash + 1) : original;
        return name.trim();
    }
}
