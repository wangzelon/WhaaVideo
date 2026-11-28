package whaa.video.source;

import java.util.LinkedHashMap;
import java.util.Map;

/** In-memory snapshot of one source execution for the admin UI. */
public record SourceExecutionProgress(
        String phase,
        int doneCount,
        int totalCount,
        String currentAddress,
        Double percent,
        String speed,
        String eta,
        String message) {

    public static SourceExecutionProgress resolving(String address) {
        return new SourceExecutionProgress("resolving", 0, 0, nullToEmpty(address), null, "", "", "解析地址");
    }

    public static SourceExecutionProgress expanding(String address) {
        return new SourceExecutionProgress("expanding", 0, 0, nullToEmpty(address), null, "", "", "展开列表");
    }

    public static SourceExecutionProgress downloading(
            int doneCount, int totalCount, String address, Double percent, String speed, String eta) {
        String message = totalCount > 0
                ? "下载中 " + (doneCount + 1) + "/" + totalCount
                : "下载中";
        return new SourceExecutionProgress(
                "downloading",
                doneCount,
                totalCount,
                nullToEmpty(address),
                percent,
                nullToEmpty(speed),
                nullToEmpty(eta),
                message);
    }

    public static SourceExecutionProgress importing(int doneCount, int totalCount, String address) {
        return new SourceExecutionProgress(
                "importing",
                doneCount,
                totalCount,
                nullToEmpty(address),
                100.0,
                "",
                "",
                "入库中 " + (doneCount + 1) + "/" + totalCount);
    }

    public Map<String, Object> toMap() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("phase", phase == null ? "" : phase);
        map.put("doneCount", doneCount);
        map.put("totalCount", totalCount);
        map.put("currentAddress", currentAddress == null ? "" : currentAddress);
        map.put("percent", percent);
        map.put("speed", speed == null ? "" : speed);
        map.put("eta", eta == null ? "" : eta);
        map.put("message", message == null ? "" : message);
        return map;
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}
