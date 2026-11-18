package whaa.video.file;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;

public interface Originals {

    void put(String key, byte[] body);

    /**
     * Stores a stream of known length without holding it in memory, so a file of
     * a few gigabytes can be uploaded.
     */
    void put(String key, InputStream body, long length) throws IOException;

    byte[] get(String key);

    void copyTo(String key, Path destination) throws IOException;

    void remove(String key);

    void removePrefix(String prefix);
}
