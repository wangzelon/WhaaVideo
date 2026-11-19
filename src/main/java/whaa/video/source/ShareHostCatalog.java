package whaa.video.source;

import java.net.URI;
import java.util.List;
import java.util.Locale;
import org.springframework.stereotype.Component;

/** Matches share-page URLs against enabled {@link ShareHost} rows. */
@Component
public class ShareHostCatalog {

    private final ShareHostRepository hosts;

    public ShareHostCatalog(ShareHostRepository hosts) {
        this.hosts = hosts;
    }

    public boolean matches(URI page) {
        String host = page.getHost();
        if (host == null || host.isBlank()) return false;
        String h = host.toLowerCase(Locale.ROOT);
        List<ShareHost> enabled = hosts.findAllByEnabledTrueOrderByHostAsc();
        for (ShareHost row : enabled) {
            if (hostMatches(h, row.host())) return true;
        }
        return false;
    }

    static boolean hostMatches(String requestHost, String configured) {
        return requestHost.equals(configured) || requestHost.endsWith("." + configured);
    }
}
