package whaa.video.source;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class WeiboStatusVideosTest {

    @Test
    @DisplayName("从 m.weibo.cn/detail 地址取出 status id")
    void extractsStatusIdFromMobileDetailUrl() {
        assertThat(WeiboStatusVideos.statusId(URI.create("https://m.weibo.cn/detail/5352537693622943")))
                .contains("5352537693622943");
        assertThat(WeiboStatusVideos.statusId(URI.create("https://m.weibo.cn/status/5352537693622943")))
                .contains("5352537693622943");
    }

    @Test
    @DisplayName("解析 statuses/show JSON 时优先选 template 分辨率最高的 mp4")
    void prefersHighestTemplateResolutionFromStatusJson() throws Exception {
        String body =
                """
                {"ok":1,"data":{"page_info":{"type":"video","object_type":"11","title":"示例视频",
                "urls":{
                  "mp4_ld_mp4":"https://cdn.example/a.mp4?template=360x640.1.0",
                  "mp4_hd_mp4":"https://cdn.example/b.mp4?template=540x960.1.0",
                  "mp4_720p_mp4":"https://cdn.example/c.mp4?template=720x1280.1.0"
                },
                "media_info":{"stream_url":"https://cdn.example/fallback.mp4","stream_url_hd":"https://cdn.example/fallback-hd.mp4"}
                }}}
                """;

        List<WeiboStatusVideos.ResolvedVideo> videos = WeiboStatusVideos.parseStatusJson(body, "5352537693622943");

        assertThat(videos).hasSize(1);
        assertThat(videos.get(0).downloadUrl()).contains("c.mp4").contains("720x1280");
        assertThat(videos.get(0).fileName()).isEqualTo("示例视频.mp4");
    }

    @Test
    @DisplayName("没有 urls 时回退到 media_info.stream_url_hd")
    void fallsBackToStreamUrlHd() throws Exception {
        String body =
                """
                {"ok":1,"data":{"page_info":{"type":"video",
                "media_info":{"stream_url":"https://cdn.example/sd.mp4","stream_url_hd":"https://cdn.example/hd.mp4"}
                }}}
                """;

        List<WeiboStatusVideos.ResolvedVideo> videos = WeiboStatusVideos.parseStatusJson(body, "12345");

        assertThat(videos).hasSize(1);
        assertThat(videos.get(0).downloadUrl()).isEqualTo("https://cdn.example/hd.mp4");
        assertThat(videos.get(0).fileName()).isEqualTo("12345.mp4");
    }

    @Test
    @DisplayName("用户报告的微博详情页形态能解析出视频直链")
    void parsesRealWeiboStatusShapeForReportedLink() throws Exception {
        String body =
                """
                {"ok":1,"data":{"id":"5352537693622943","page_info":{"type":"video","object_type":"11",
                "title":"","page_title":"超自然起司饼的微博视频",
                "urls":{
                  "mp4_720p_mp4":"https://f.video.weibocdn.com/o0/m3GoK1x3.mp4?label=mp4_720p&template=720x1092.24.0",
                  "mp4_hd_mp4":"https://f.video.weibocdn.com/o0/d6yffGzI.mp4?label=mp4_hd&template=540x816.24.0",
                  "mp4_ld_mp4":"https://f.video.weibocdn.com/o0/d6yffGzI.mp4?label=mp4_ld&template=360x544.24.0"
                },
                "media_info":{"stream_url":"https://f.video.weibocdn.com/o0/d6yffGzI.mp4","stream_url_hd":"https://f.video.weibocdn.com/o0/d6yffGzI.mp4"}
                }}}
                """;

        List<WeiboStatusVideos.ResolvedVideo> videos =
                WeiboStatusVideos.parseStatusJson(body, "5352537693622943");

        assertThat(videos).hasSize(1);
        assertThat(videos.get(0).downloadUrl()).contains("720x1092");
        assertThat(videos.get(0).fileName()).isEqualTo("超自然起司饼的微博视频.mp4");
    }
}
