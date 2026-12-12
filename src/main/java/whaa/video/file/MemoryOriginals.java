package whaa.video.file;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnExpression("'${whaa.storage.endpoint:}'.isBlank()")
class MemoryOriginals implements Originals {

    private final Map<String, byte[]> stored = new ConcurrentHashMap<>();

    @Override
    public void put(String key, byte[] body) {
        stored.put(key, body.clone());
    }

    @Override
    public void put(String key, InputStream body, long length) throws IOException {
        stored.put(key, body.readAllBytes());
    }

    @Override
    public byte[] get(String key) {
        return read(key).clone();
    }

    @Override
    public StoredObject open(String key) {
        byte[] body = read(key).clone();
        return new StoredObject(body.length, new ByteArrayInputStream(body));
    }

    @Override
    public boolean exists(String key) {
        return stored.containsKey(key);
    }

    private byte[] read(String key) {
        byte[] body = stored.get(key);
        if (body == null) {
            throw new IllegalArgumentException("Stored file content is missing");
        }
        return body;
    }

    @Override
    public void copyTo(String key, Path destination) throws IOException {
        Files.write(destination, get(key));
    }

    @Override
    public void remove(String key) {
        stored.remove(key);
    }

    @Override
    public void removePrefix(String prefix) {
        stored.keySet().removeIf(key -> key.startsWith(prefix));
    }
}
