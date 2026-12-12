package whaa.video.file;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.FetchType;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import org.hibernate.annotations.BatchSize;
import jakarta.persistence.Enumerated;
import jakarta.persistence.EnumType;
import java.time.Instant;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import whaa.video.directory.Directory;

@Entity
@Table(
        name = "library_file",
        indexes = {
            @Index(name = "library_file_ingested_at_idx", columnList = "ingested_at"),
            @Index(name = "library_file_directory_ingested_idx", columnList = "directory_id, ingested_at")
        })
public class LibraryFile {

    @Id
    private UUID id;

    @Column(nullable = false)
    private String name;

    @ManyToOne(optional = false)
    @JoinColumn(name = "directory_id", nullable = false)
    private Directory directory;

    @Column(nullable = false)
    private Instant ingestedAt;

    @Column(nullable = false)
    private String objectKey;

    private String playbackKey;

    @Enumerated(EnumType.STRING)
    @Column(length = 20)
    private VideoStatus videoStatus;

    @Column(length = 2000)
    private String transcodeError;

    @Column(length = 255)
    private String contentExtension;

    @BatchSize(size = 64)
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(
            name = "library_file_tag",
            joinColumns = @JoinColumn(name = "file_id"),
            indexes = @Index(name = "library_file_tag_text_idx", columnList = "tag_text"))
    @Column(name = "tag_text", nullable = false)
    private Set<String> tags = new HashSet<>();

    protected LibraryFile() {}

    public LibraryFile(String name, Directory directory, Instant ingestedAt, String objectKey) {
        this.id = UUID.randomUUID();
        this.name = name;
        this.directory = directory;
        this.ingestedAt = ingestedAt;
        this.objectKey = objectKey;
        this.contentExtension = FileFormats.extensionOf(name);
        if (video()) {
            this.videoStatus = VideoStatus.PENDING;
        }
    }

    public UUID id() {
        return id;
    }

    public String name() {
        return name;
    }

    public Directory directory() {
        return directory;
    }

    public Instant ingestedAt() {
        return ingestedAt;
    }

    public String objectKey() {
        return objectKey;
    }

    public String playbackKey() {
        return playbackKey;
    }

    public VideoStatus videoStatus() {
        if (!video()) {
            return null;
        }
        return videoStatus == null ? VideoStatus.FAILED : videoStatus;
    }

    public String transcodeError() {
        return transcodeError;
    }

    public void markTranscodePending() {
        this.videoStatus = VideoStatus.PENDING;
        this.transcodeError = null;
        this.playbackKey = null;
    }

    public boolean video() {
        return FileFormats.video(contentExtension());
    }

    public String contentExtension() {
        return contentExtension == null ? FileFormats.extensionOf(name) : contentExtension;
    }

    public void rename(String name) {
        if (contentExtension == null) {
            contentExtension = FileFormats.extensionOf(this.name);
        }
        this.name = name;
    }

    public void moveTo(Directory directory) {
        this.directory = directory;
    }

    public List<String> tags() {
        return tags.stream().sorted().toList();
    }

    public void replaceTags(Collection<String> next) {
        tags.clear();
        tags.addAll(next);
    }

    public boolean previewable() {
        return FileFormats.previewable(contentExtension());
    }

    public boolean watchable() {
        return video() && videoStatus() == VideoStatus.READY;
    }

    public boolean officeDocument() {
        return FileFormats.officeDocument(contentExtension());
    }
}
