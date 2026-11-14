package whaa.video.file;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import whaa.video.directory.Directory;

public interface LibraryFileRepository extends JpaRepository<LibraryFile, UUID> {

    List<LibraryFile> findAllByOrderByIngestedAtDesc();

    List<LibraryFile> findByDirectoryOrderByIngestedAtDesc(Directory directory);

    @Query("select distinct t from LibraryFile f join f.tags t order by t")
    List<String> tagsInUse();

    @Query("""
            select f from LibraryFile f
            where lower(f.name) like lower(concat('%', :text, '%')) escape '\\'
               or exists (
                    select tagged from LibraryFile tagged join tagged.tags tag
                    where tagged = f and lower(tag) like lower(concat('%', :text, '%')) escape '\\')
            order by f.ingestedAt desc
            """)
    List<LibraryFile> search(@Param("text") String text);
}
