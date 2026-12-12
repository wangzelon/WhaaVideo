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

    /**
     * Opens the stored bytes so a response can write them through without
     * holding the whole object in memory. The caller closes the stream.
     * A missing key throws {@link IllegalArgumentException}.
     */
    StoredObject open(String key);

    boolean exists(String key);

    void copyTo(String key, Path destination) throws IOException;

    void remove(String key);

    void removePrefix(String prefix);

    /** A stored object ready to stream. {@code length} is -1 when the store does not know it. */
    record StoredObject(long length, InputStream body) implements AutoCloseable {
        @Override
        public void close() throws IOException {
            body.close();
        }
    }
}
