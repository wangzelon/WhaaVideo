package whaa.video.file;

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
    public void remove(String key) {
        stored.remove(key);
    }
}
