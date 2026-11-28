package whaa.video.source;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Optional;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class UnlockPlayStreamResolverTest {

    private HttpServer server;
    private URI base;
    private final AtomicReference<String> lastUnlockBody = new AtomicReference<>();
    private String pageHtml;
    private String unlockJson;

    @BeforeEach
    void startServer() throws IOException {
        lastUnlockBody.set(null);
        pageHtml = unlockPageHtml(
                "294668",
                "1",
                "1",
                "tokensecret",
                "攻略頂美校花母狗這身材我是真喜歡肏到胸晃腿軟 - 黄色仓库-hsck.pw",
                "攻略頂美校花母狗這身材我是真喜歡肏到胸晃腿軟");
        String stream = "https://cdn.example.com/video/m3u8/2026/11/27/abc/index.m3u8";
        unlockJson = "{\"ok\":true,\"u\":\""
                + Base64.getEncoder().encodeToString(stream.getBytes(StandardCharsets.UTF_8))
                + "\"}";
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v5/demo.html", exchange -> {
            byte[] body = pageHtml.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "text/html; charset=utf-8");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        server.createContext("/static/count.php", exchange -> {
            lastUnlockBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] body = unlockJson.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json; charset=utf-8");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        server.createContext("/plain.html", exchange -> {
            byte[] body = "<html><body>no player</body></html>".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "text/html; charset=utf-8");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        server.setExecutor(Executors.newCachedThreadPool());
        server.start();
        base = URI.create("http://127.0.0.1:" + server.getAddress().getPort());
    }

    @AfterEach
    void stopServer() {
        if (server != null) server.stop(0);
    }

    @Test
    @DisplayName("从解锁脚本抽出 AID 等字段")
    void parsesUnlockParamsFromScript() {
        UnlockPlayStreamResolver.UnlockParams params = UnlockPlayStreamResolver.parseUnlockParams(
                unlockPageHtml("a", "b", "c", "k", "Film - Site", "Film"));
        assertThat(params).isNotNull();
        assertThat(params.aid()).isEqualTo("a");
        assertThat(params.asid()).isEqualTo("b");
        assertThat(params.anid()).isEqualTo("c");
        assertThat(params.ak()).isEqualTo("k");
    }

    @Test
    @DisplayName("普通页没有解锁脚本时不解出参数")
    void plainPageHasNoUnlockParams() {
        assertThat(UnlockPlayStreamResolver.parseUnlockParams("<html><body>hi</body></html>")).isNull();
    }

    @Test
    @DisplayName("用 HTML title 去掉站点后缀作为片名，不看面板区块标题")
    void parsesPageTitleFromHtmlTitle() {
        assertThat(UnlockPlayStreamResolver.parsePageTitle(
                        unlockPageHtml("a", "b", "c", "k", "Film A - Site", "面板片名")))
                .isEqualTo("Film A");
        assertThat(UnlockPlayStreamResolver.parsePageTitle(
                        "<html><head><title>只有标题 - 黄色仓库</title></head><body>"
                                + "<div class=\"stui-pannel__head\"><h3 class=\"title\">目录</h3></div>"
                                + "</body></html>"))
                .isEqualTo("只有标题");
        assertThat(UnlockPlayStreamResolver.parsePageTitle("<html><body>no title</body></html>"))
                .isEmpty();
    }

    @Test
    @DisplayName("模拟点击解锁后拿到 m3u8 并带上原页 referer")
    void resolvesM3u8ThroughUnlockEndpoint() {
        UnlockPlayStreamResolver resolver = new UnlockPlayStreamResolver(new ObjectMapper());
        URI page = base.resolve("/v5/demo.html");

        Optional<UnlockPlayStreamResolver.ResolvedStream> resolved = resolver.resolve(page);

        assertThat(resolved).isPresent();
        assertThat(resolved.get().stream().toString())
                .isEqualTo("https://cdn.example.com/video/m3u8/2026/11/27/abc/index.m3u8");
        assertThat(resolved.get().referer()).isEqualTo(page);
        assertThat(resolved.get().pageTitle()).isEqualTo("攻略頂美校花母狗這身材我是真喜歡肏到胸晃腿軟");
        assertThat(lastUnlockBody.get()).contains("id=294668");
        assertThat(lastUnlockBody.get()).contains("tk=tokensecret");
        assertThat(lastUnlockBody.get()).contains("g=1");
    }

    @Test
    @DisplayName("无解锁脚本的页面返回 empty，交给 yt-dlp")
    void plainPageReturnsEmpty() {
        UnlockPlayStreamResolver resolver = new UnlockPlayStreamResolver(new ObjectMapper());
        assertThat(resolver.resolve(base.resolve("/plain.html"))).isEmpty();
        assertThat(lastUnlockBody.get()).isNull();
    }

    @Test
    @DisplayName("解锁接口失败时返回 empty")
    void unlockFailureReturnsEmpty() {
        unlockJson = "{\"ok\":false,\"err\":\"denied\"}";
        UnlockPlayStreamResolver resolver = new UnlockPlayStreamResolver(new ObjectMapper());
        assertThat(resolver.resolve(base.resolve("/v5/demo.html"))).isEmpty();
    }

    private static String unlockPageHtml(
            String aid, String asid, String anid, String ak, String htmlTitle, String panelTitle) {
        return """
                <html><head><title>%s</title></head><body>
                <div class="stui-pannel clearfix"><div class="stui-pannel__head clearfix"><h3 class="title">目录</h3></div></div>
                <div class="stui-pannel clearfix"><div class="stui-pannel__head clearfix"><h3 class="title">%s</h3></div></div>
                <button id="go_btn">play</button>
                <script>
                (function(){
                  var AID='%s', ASID='%s', ANID='%s', AK='%s';
                  function mountPlayer(u){ window.MacPlayer={PlayUrl:u}; }
                  var ep='/' + ['st','atic','/','count','.php'].join('');
                  // mountPlayer(atob(r.u));
                })();
                </script>
                </body></html>
                """
                .formatted(htmlTitle, panelTitle, aid, asid, anid, ak); // panel titles ignored for filename
    }
}
