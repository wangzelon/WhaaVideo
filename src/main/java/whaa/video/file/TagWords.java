package whaa.video.file;

import java.util.LinkedHashSet;
import java.util.List;

public final class TagWords {

    private TagWords() {}

    public static List<String> distinct(List<String> words) {
        LinkedHashSet<String> distinct = new LinkedHashSet<>();
        for (String word : words) {
            if (word == null) {
                continue;
            }
            String trimmed = word.trim();
            if (!trimmed.isEmpty()) {
                distinct.add(trimmed);
            }
        }
        return List.copyOf(distinct);
    }
}
