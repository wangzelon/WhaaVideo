package whaa.video.file;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;
import whaa.video.directory.Directory;

public interface LibraryFileRepository extends JpaRepository<LibraryFile, UUID> {

    List<LibraryFile> findAllByVideoStatus(VideoStatus status);

    @Modifying(clearAutomatically = true)
    @Transactional
    @Query("update LibraryFile f set f.playbackKey = :key, f.videoStatus = :status, f.transcodeError = null where f.id = :id")
    int markVideoReady(@Param("id") UUID id, @Param("key") String key, @Param("status") VideoStatus status);

    @Modifying(clearAutomatically = true)
    @Transactional
    @Query("update LibraryFile f set f.videoStatus = :status, f.transcodeError = :error where f.id = :id")
    int markVideoFailed(
            @Param("id") UUID id, @Param("status") VideoStatus status, @Param("error") String error);

    org.springframework.data.domain.Page<LibraryFile> findAllByOrderByIngestedAtDesc(
            org.springframework.data.domain.Pageable pageable);

    List<LibraryFile> findByDirectoryOrderByIngestedAtDesc(Directory directory);

    org.springframework.data.domain.Page<LibraryFile> findByDirectoryOrderByIngestedAtDesc(
            Directory directory, org.springframework.data.domain.Pageable pageable);

    @Query("select distinct t from LibraryFile f join f.tags t order by t")
    List<String> tagsInUse();

    @Query(
            value = """
            select f from LibraryFile f
            where lower(f.name) like lower(concat('%', :text, '%')) escape '\\'
               or exists (
                    select tagged from LibraryFile tagged join tagged.tags tag
                    where tagged = f and lower(tag) like lower(concat('%', :text, '%')) escape '\\')
            """,
            countQuery = """
            select count(f) from LibraryFile f
            where lower(f.name) like lower(concat('%', :text, '%')) escape '\\'
               or exists (
                    select tagged from LibraryFile tagged join tagged.tags tag
                    where tagged = f and lower(tag) like lower(concat('%', :text, '%')) escape '\\')
            """)
    org.springframework.data.domain.Page<LibraryFile> search(
            @Param("text") String text, org.springframework.data.domain.Pageable pageable);
}
