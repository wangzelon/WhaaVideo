package whaa.video.directory;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.util.UUID;

@Entity
@Table(name = "library_directory")
public class Directory {

    @Id
    @GeneratedValue
    private UUID id;

    @Column(nullable = false)
    private String name;

    @ManyToOne
    @JoinColumn(name = "parent_id")
    private Directory parent;

    @Column(nullable = false)
    private boolean root;

    protected Directory() {}

    public Directory(String name, Directory parent) {
        this.name = name;
        this.parent = parent;
        this.root = false;
    }

    public static Directory root() {
        Directory directory = new Directory();
        directory.name = "根目录";
        directory.root = true;
        return directory;
    }

    public UUID id() {
        return id;
    }

    public String name() {
        return name;
    }

    public boolean isRoot() {
        return root;
    }

    public Directory parent() {
        return parent;
    }

    public void rename(String name) {
        this.name = name;
    }

    public void moveTo(Directory parent) {
        this.parent = parent;
    }
}
