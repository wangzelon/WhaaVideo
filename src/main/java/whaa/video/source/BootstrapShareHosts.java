package whaa.video.source;

import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

@Component
@Order(20)
public class BootstrapShareHosts implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(BootstrapShareHosts.class);

    private final ShareHostRepository hosts;

    public BootstrapShareHosts(ShareHostRepository hosts) {
        this.hosts = hosts;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (hosts.count() > 0) return;
        List<ShareHost> defaults = List.of(
                row("xiaohongshu.com", "小红书"),
                row("xiaohongshu.cn", "小红书"),
                row("xhslink.com", "小红书短链"),
                row("xhslink.cn", "小红书短链"),
                row("rednote.com", "小红书"),
                row("rednote.cn", "小红书"),
                row("douyin.com", "抖音"),
                row("iesdouyin.com", "抖音"),
                row("amemv.com", "抖音"),
                row("snssdk.com", "抖音"),
                row("ixigua.com", "西瓜视频"),
                row("toutiao.com", "头条"),
                row("tiktok.com", "TikTok"),
                row("kuaishou.com", "快手"),
                row("kuaishouapp.com", "快手"),
                row("kuaishou.cn", "快手"),
                row("gifshow.com", "快手"),
                row("chenzhongtech.com", "快手短链"),
                row("kwai.com", "快手"),
                row("kwai-pro.com", "快手"),
                row("yxixy.com", "快手"),
                row("bilibili.com", "B站"),
                row("bilibili.tv", "B站"),
                row("bilibili.cn", "B站"),
                row("b23.tv", "B站短链"),
                row("bili2233.cn", "B站短链"),
                row("bili22.cn", "B站短链"),
                row("bili23.cn", "B站短链"),
                row("bili33.cn", "B站短链"),
                row("acg.tv", "B站"),
                row("bigfun.cn", "B站"),
                row("iqiyi.com", "爱奇艺"),
                row("iqiyi.cn", "爱奇艺"),
                row("iq.com", "爱奇艺"),
                row("pps.tv", "爱奇艺"),
                row("71.am", "爱奇艺短链"),
                row("qiyi.com", "爱奇艺"),
                row("qy.net", "爱奇艺"),
                row("v.qq.com", "腾讯视频"),
                row("video.qq.com", "腾讯视频"),
                row("film.qq.com", "腾讯视频"),
                row("media.qq.com", "腾讯视频"),
                row("url.cn", "腾讯短链"),
                row("youku.com", "优酷"),
                row("youku.cn", "优酷"),
                row("soku.com", "优酷"),
                row("tudou.com", "土豆"),
                row("laifeng.com", "优酷"),
                row("weibo.com", "微博"),
                row("weibo.cn", "微博"),
                row("m.weibo.cn", "微博"),
                row("video.weibo.com", "微博视频"),
                row("h5.video.weibo.com", "微博视频"),
                row("tv.weibo.com", "微博视频"),
                row("t.cn", "微博短链"),
                row("wb.to", "微博短链"),
                row("sinaurl.cn", "微博短链"));
        hosts.saveAll(defaults);
        log.info("Seeded {} default share hosts", defaults.size());
    }

    private static ShareHost row(String host, String label) {
        return new ShareHost(host, label, true);
    }
}
