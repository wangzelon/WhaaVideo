package whaa.video.directory;

import java.text.Collator;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class DirectoryNames {

    private DirectoryNames() {}

    public static List<Directory> byPinyin(List<Directory> directories) {
        Collator pinyin = Collator.getInstance(Locale.CHINA);
        return directories.stream().sorted(Comparator.comparing(Directory::name, pinyin)).toList();
    }

    public static String normalized(String name) {
        int start = 0;
        int end = name.length();
        while (start < end && isSpace(name.charAt(start))) {
            start++;
        }
        while (end > start && isSpace(name.charAt(end - 1))) {
            end--;
        }
        return name.substring(start, end);
    }

    private static boolean isSpace(char character) {
        return Character.isWhitespace(character) || Character.isSpaceChar(character);
    }

    public static Map<String, String> listed(Directory directory) {
        return Map.of("id", directory.id().toString(), "name", directory.name());
    }
}
