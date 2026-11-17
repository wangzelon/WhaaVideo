package whaa.video.file;

import java.io.IOException;
import java.nio.file.Path;

public interface Originals {

    void put(String key, byte[] body);

    byte[] get(String key);

    void copyTo(String key, Path destination) throws IOException;

    void remove(String key);

    void removePrefix(String prefix);
}
