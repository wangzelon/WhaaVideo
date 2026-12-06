package whaa.video.source;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;
import whaa.video.directory.Directory;

@Entity
@Table(name = "ingest_source")
public class IngestSource {

    @Id
    private UUID id;

    @Column(nullable = false)
    private String name;

    @ManyToOne(optional = false)
    @JoinColumn(name = "directory_id", nullable = false)
    private Directory directory;

    @Column(nullable = false, length = 20000)
    private String sourceText;

    @Column(nullable = false)
    private boolean page;

    /** Null on rows created before kinds existed; those are video sources. */
    @Enumerated(EnumType.STRING)
    @Column(length = 16)
    private SourceKind kind;

    /** {@code pdf} or {@code docx} for an article source. Unused for video. */
    @Column(length = 8)
    private String documentFormat;

    private Integer cycleMinutes;

    private Instant nextRunAt;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "ingest_source_address", joinColumns = @JoinColumn(name = "source_id"))
    @Column(name = "address", nullable = false, length = 2048)
    private Set<String> ingestedAddresses = new LinkedHashSet<>();

    private Instant lastStartedAt;
    private Instant lastFinishedAt;
    private Integer lastImportedCount;

    @Column(length = 2000)
    private String lastError;

    protected IngestSource() {}

    public IngestSource(
            String name,
            Directory directory,
            String sourceText,
            boolean page,
            Integer cycleMinutes,
            SourceKind kind,
            String documentFormat) {
        this.id = UUID.randomUUID();
        this.name = name;
        this.directory = directory;
        this.sourceText = sourceText;
        this.page = page;
        this.kind = kind == null ? SourceKind.VIDEO : kind;
        this.documentFormat = documentFormat;
        setCycleMinutes(cycleMinutes);
    }

    public UUID id() { return id; }
    public String name() { return name; }
    public Directory directory() { return directory; }
    public String sourceText() { return sourceText; }
    public boolean page() { return page; }
    public SourceKind kind() { return kind == null ? SourceKind.VIDEO : kind; }
    public String documentFormat() { return documentFormat; }
    public Integer cycleMinutes() { return cycleMinutes; }
    public Instant nextRunAt() { return nextRunAt; }
    public boolean seen(String address) { return ingestedAddresses.contains(address); }
    public void markIngested(String address) { ingestedAddresses.add(address); }
    public Instant lastStartedAt() { return lastStartedAt; }
    public Instant lastFinishedAt() { return lastFinishedAt; }
    public Integer lastImportedCount() { return lastImportedCount; }
    public String lastError() { return lastError; }

    public void update(
            String name,
            Directory directory,
            String sourceText,
            boolean page,
            SourceKind kind,
            String documentFormat) {
        this.name = name;
        this.directory = directory;
        this.sourceText = sourceText;
        this.page = page;
        this.kind = kind == null ? SourceKind.VIDEO : kind;
        this.documentFormat = this.kind == SourceKind.ARTICLE ? documentFormat : null;
    }

    public void setCycleMinutes(Integer cycleMinutes) {
        if (cycleMinutes != null && (cycleMinutes < 60 || cycleMinutes > 2_628_000)) {
            throw new IllegalArgumentException("周期不得短于 1 小时或超过 5 年");
        }
        this.cycleMinutes = cycleMinutes;
        this.nextRunAt = cycleMinutes == null ? null : Instant.now().plusSeconds(cycleMinutes.longValue() * 60);
    }

    public void skipDueCycles(Instant now) {
        if (cycleMinutes == null || nextRunAt == null) return;
        long interval = cycleMinutes.longValue() * 60;
        while (!nextRunAt.isAfter(now)) nextRunAt = nextRunAt.plusSeconds(interval);
    }

    public void start(Instant at) {
        lastStartedAt = at;
        lastFinishedAt = null;
        lastError = null;
        if (cycleMinutes != null) nextRunAt = at.plusSeconds(cycleMinutes.longValue() * 60);
    }

    public void finish(Instant at, int imported, String error) {
        lastFinishedAt = at;
        lastImportedCount = imported;
        lastError = error;
    }
}
