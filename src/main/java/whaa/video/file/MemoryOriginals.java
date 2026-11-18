package whaa.video.file;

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
        byte[] body = stored.get(key);
        if (body == null) {
            throw new IllegalArgumentException("Stored file content is missing");
        }
        return body.clone();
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
