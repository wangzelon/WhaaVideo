package whaa.video.directory;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface DirectoryRepository extends JpaRepository<Directory, UUID> {

    Optional<Directory> findByRootTrue();

    List<Directory> findByParent(Directory parent);

    @Query("select d from Directory d where d.parent = :parent and lower(d.name) = lower(:name)")
    Optional<Directory> findByParentAndNameIgnoreCase(@Param("parent") Directory parent, @Param("name") String name);
}
