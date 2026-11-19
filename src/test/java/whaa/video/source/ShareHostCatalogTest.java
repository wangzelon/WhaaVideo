package whaa.video.source;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ShareHostCatalogTest {

    @Test
    @DisplayName("主机等于配置或以点加配置结尾即命中")
    void hostMatchesExactAndSuffix() {
        assertThat(ShareHostCatalog.hostMatches("douyin.com", "douyin.com")).isTrue();
        assertThat(ShareHostCatalog.hostMatches("www.douyin.com", "douyin.com")).isTrue();
        assertThat(ShareHostCatalog.hostMatches("v.douyin.com", "douyin.com")).isTrue();
        assertThat(ShareHostCatalog.hostMatches("notdouyin.com", "douyin.com")).isFalse();
        assertThat(ShareHostCatalog.hostMatches("m.weibo.cn", "weibo.cn")).isTrue();
        assertThat(ShareHostCatalog.hostMatches("t.cn", "t.cn")).isTrue();
    }

    @Test
    @DisplayName("规范化主机：小写、去协议路径、拒绝空值")
    void normalizesHost() {
        assertThat(ShareHost.normalizeHost(" HTTPS://WWW.DouYin.com/path "))
                .isEqualTo("www.douyin.com");
        assertThatThrownBy(() -> ShareHost.normalizeHost(" "))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ShareHost.normalizeHost("host:8080"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
