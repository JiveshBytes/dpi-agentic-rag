package tf.dpi.storage;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import tf.dpi.model.IngestionCheckpoint;

/**
 * Repository for ingestion checkpoints that track per-source processing progress.
 */
@Repository
public interface CheckpointRepository extends JpaRepository<IngestionCheckpoint, UUID> {

    Optional<IngestionCheckpoint> findByStageAndSourceIndex(String stage, String sourceIndex);

    List<IngestionCheckpoint> findAllByStageAndSourceIndexStartingWithOrderBySourceIndexAsc(
            String stage, String sourceIndexPrefix);

    @Modifying
    @Query(value = """
            INSERT INTO ingestion_checkpoint (id, stage, source_index, status, updated_at)
            VALUES (:id, :stage, :sourceIndex, 'RUNNING', :updatedAt)
            ON CONFLICT (stage, source_index) DO NOTHING
            """, nativeQuery = true)
    int claimIfAbsent(@Param("id") UUID id,
                      @Param("stage") String stage,
                      @Param("sourceIndex") String sourceIndex,
                      @Param("updatedAt") Instant updatedAt);
}
