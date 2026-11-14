package whaa.video.directory;

import jakarta.annotation.PostConstruct;
import jakarta.persistence.EntityManagerFactory;
import org.springframework.stereotype.Component;

@Component
class RootDirectory {

    private final DirectoryRepository directories;

    RootDirectory(DirectoryRepository directories, EntityManagerFactory schema) {
        this.directories = directories;
        schema.getMetamodel();
    }

    @PostConstruct
    void ensure() {
        if (directories.findByRootTrue().isEmpty()) {
            directories.save(Directory.root());
        }
    }
}
