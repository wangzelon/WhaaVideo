package whaa.video.source;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Mutable per-source execution progress for the admin UI (supports parallel download lanes). */
public final class SourceExecutionProgress {

    private volatile String phase = "";
    private volatile int doneCount;
    private volatile int totalCount;
    private volatile String currentAddress = "";
    private volatile Double percent;
    private volatile String speed = "";
    private volatile String eta = "";
    private volatile String message = "";
    private final ConcurrentHashMap<Integer, DownloadLane> downloads = new ConcurrentHashMap<>();

    public void resolving(String address) {
        clearDownloads();
        phase = "resolving";
        doneCount = 0;
        totalCount = 0;
        currentAddress = nullToEmpty(address);
        percent = null;
        speed = "";
        eta = "";
        message = "解析地址";
    }

    public void articleStep(String address, String step, int done, int total) {
        clearDownloads();
        phase = "article";
        doneCount = Math.max(0, done);
        totalCount = Math.max(0, total);
        currentAddress = nullToEmpty(address);
        percent = totalCount == 0 ? null : Math.min(100.0, doneCount * 100.0 / totalCount);
        speed = "";
        eta = "";
        message = totalCount > 0 ? step + " " + doneCount + "/" + totalCount : step;
    }

    public void expanding(String address) {
        clearDownloads();
        phase = "expanding";
        doneCount = 0;
        totalCount = 0;
        currentAddress = nullToEmpty(address);
        percent = null;
        speed = "";
        eta = "";
        message = "展开列表";
    }

    public void beginDownloads(int total) {
        clearDownloads();
        phase = "downloading";
        doneCount = 0;
        totalCount = Math.max(0, total);
        currentAddress = "";
        percent = null;
        speed = "";
        eta = "";
        message = totalCount > 0 ? "下载中 0/" + totalCount : "下载中";
    }

    public void setDoneCount(int done) {
        doneCount = Math.max(0, done);
        if ("downloading".equals(phase) || "importing".equals(phase)) {
            message = totalCount > 0 ? "下载中 " + doneCount + "/" + totalCount : "下载中";
        }
        refreshSummaryFromDownloads();
    }

    /**
     * Upsert an active download lane. {@code index} is 1-based position in the pending queue.
     *
     * @return true when the change is worth logging
     */
    public boolean putDownload(
            int index, String lanePhase, String address, Double lanePercent, String laneSpeed, String laneEta) {
        String normalizedPhase = nullToEmpty(lanePhase).isBlank() ? "downloading" : lanePhase;
        DownloadLane previous = downloads.get(index);
        DownloadLane next = new DownloadLane(
                index,
                totalCount,
                normalizedPhase,
                nullToEmpty(address),
                lanePercent,
                nullToEmpty(laneSpeed),
                nullToEmpty(laneEta));
        downloads.put(index, next);
        phase = "importing".equals(normalizedPhase) ? "importing" : "downloading";
        refreshSummaryFromDownloads();
        return shouldLog(previous, next);
    }

    public DownloadLane removeDownload(int index) {
        DownloadLane removed = downloads.remove(index);
        refreshSummaryFromDownloads();
        return removed;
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
        List<Map<String, Object>> lanes = new ArrayList<>();
        downloads.values().stream()
                .sorted(Comparator.comparingInt(DownloadLane::index))
                .forEach(lane -> lanes.add(lane.toMap()));
        map.put("downloads", lanes);
        return map;
    }

    String logLine(java.util.UUID id) {
        List<DownloadLane> lanes = downloads.values().stream()
                .sorted(Comparator.comparingInt(DownloadLane::index))
                .toList();
        if (!lanes.isEmpty()) {
            StringBuilder detail = new StringBuilder();
            for (DownloadLane lane : lanes) {
                if (detail.length() > 0) detail.append(" | ");
                detail.append(lane.index)
                        .append('/')
                        .append(lane.totalCount)
                        .append(' ')
                        .append(lane.percent == null ? "-" : String.format(Locale.ROOT, "%.1f", lane.percent))
                        .append('%')
                        .append(' ')
                        .append(lane.speed.isBlank() ? "-" : lane.speed)
                        .append(' ')
                        .append(shortAddress(lane.address));
            }
            return String.format(
                    Locale.ROOT,
                    "source %s [%s] done %d/%d active {%s}",
                    id,
                    phase,
                    doneCount,
                    totalCount,
                    detail);
        }
        return String.format(
                Locale.ROOT,
                "source %s [%s] %d/%d %s%% %s %s",
                id,
                phase,
                doneCount,
                totalCount,
                percent == null ? "-" : String.format(Locale.ROOT, "%.1f", percent),
                speed == null || speed.isBlank() ? "-" : speed,
                shortAddress(currentAddress));
    }

    private static boolean shouldLog(DownloadLane previous, DownloadLane next) {
        if (previous == null) return true;
        if (!previous.phase.equals(next.phase)) return true;
        if (!previous.address.equals(next.address)) return true;
        double before = previous.percent == null ? -1 : previous.percent;
        double after = next.percent == null ? -1 : next.percent;
        return Math.floor(before) != Math.floor(after);
    }

    private void refreshSummaryFromDownloads() {
        List<DownloadLane> lanes = downloads.values().stream()
                .sorted(Comparator.comparingInt(DownloadLane::index))
                .toList();
        if (lanes.isEmpty()) {
            if ("downloading".equals(phase) || "importing".equals(phase)) {
                currentAddress = "";
                percent = null;
                speed = "";
                eta = "";
                message = totalCount > 0 ? "下载中 " + doneCount + "/" + totalCount : "下载中";
            }
            return;
        }
        DownloadLane first = lanes.get(0);
        currentAddress = first.address;
        percent = first.percent;
        speed = first.speed;
        eta = first.eta;
        if (lanes.size() == 1) {
            message = first.message();
        } else {
            message = "下载中 " + doneCount + "/" + totalCount + "（并行 " + lanes.size() + "）";
        }
    }

    private void clearDownloads() {
        downloads.clear();
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    private static String shortAddress(String address) {
        if (address == null || address.isBlank()) return "";
        return address.length() > 96 ? address.substring(0, 96) + "…" : address;
    }

    /** One active parallel download/import lane. */
    public record DownloadLane(
            int index,
            int totalCount,
            String phase,
            String address,
            Double percent,
            String speed,
            String eta) {

        String message() {
            if ("importing".equals(phase)) {
                return totalCount > 0 ? "入库中 " + index + "/" + totalCount : "入库中";
            }
            return totalCount > 0 ? "下载中 " + index + "/" + totalCount : "下载中";
        }

        Map<String, Object> toMap() {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("index", index);
            map.put("totalCount", totalCount);
            map.put("phase", phase == null ? "" : phase);
            map.put("currentAddress", address == null ? "" : address);
            map.put("percent", percent);
            map.put("speed", speed == null ? "" : speed);
            map.put("eta", eta == null ? "" : eta);
            map.put("message", message());
            return map;
        }
    }
}
