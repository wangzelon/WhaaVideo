package whaa.video.file;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import whaa.video.directory.Directory;

public interface LibraryFileRepository extends JpaRepository<LibraryFile, UUID> {

    List<LibraryFile> findAllByOrderByIngestedAtDesc();

    List<LibraryFile> findByDirectoryOrderByIngestedAtDesc(Directory directory);
}
