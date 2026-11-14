package whaa.video.file;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import whaa.video.directory.Directory;

@Entity
@Table(name = "library_file")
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

    protected LibraryFile() {}

    public LibraryFile(String name, Directory directory, Instant ingestedAt, String objectKey) {
        this.id = UUID.randomUUID();
        this.name = name;
        this.directory = directory;
        this.ingestedAt = ingestedAt;
        this.objectKey = objectKey;
    }

    public UUID id() {
        return id;
    }

    public String name() {
        return name;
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

    public void rename(String name) {
        this.name = name;
    }

    public void moveTo(Directory directory) {
        this.directory = directory;
    }

    public boolean previewable() {
        return false;
    }

    public boolean watchable() {
        return false;
    }
}
