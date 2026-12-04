package tf.dpi.ingestion;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import tf.dpi.model.IngestionCheckpoint;
import tf.dpi.storage.CheckpointRepository;

/**
 * Service that tracks ingestion progress per source so logs are not processed twice.
 */
@Service
public class CheckpointService {

    private static final Logger log = LoggerFactory.getLogger(CheckpointService.class);

    private final CheckpointRepository checkpointRepository;
    private final String stage;
    private final String sourceIndex;
    private Instant pendingTimestamp;

    @Autowired
    public CheckpointService(CheckpointRepository checkpointRepository,
                             @Value("${mosip.stage}") String stage,
                             @Value("${mosip.elasticsearch.index:niraqa1.ida.auth_transaction}") String sourceIndex) {
        this.checkpointRepository = checkpointRepository;
        this.stage = stage;
        this.sourceIndex = sourceIndex;
    }

    public Instant getLastTimestamp() {
        if (pendingTimestamp != null) {
            return pendingTimestamp;
        }
        return checkpointRepository.findByStageAndSourceIndex(stage, sourceIndex)
                .map(IngestionCheckpoint::getLastProcessedTimestamp)
                .filter(timestamp -> timestamp != null)
                .orElse(Instant.EPOCH);
    }

    public List<DailyIndexStatus> getDailyIndexStatuses(String indexPrefix) {
        return checkpointRepository
                .findAllByStageAndSourceIndexStartingWithOrderBySourceIndexAsc(stage, indexPrefix)
                .stream()
                .map(checkpoint -> new DailyIndexStatus(
                        checkpoint.getSourceIndex(), checkpoint.getStatus(), checkpoint.getUpdatedAt()))
                .toList();
    }

    @Transactional
    public DailyIndexClaim claimDailyIndex(String dailyIndex) {
        int inserted = checkpointRepository.claimIfAbsent(
                UUID.randomUUID(), stage, dailyIndex, Instant.now());
        if (inserted == 1) {
            log.info("Claimed on-demand ingestion checkpoint for {}", dailyIndex);
            return DailyIndexClaim.CLAIMED;
        }

        String status = checkpointRepository.findByStageAndSourceIndex(stage, dailyIndex)
                .map(IngestionCheckpoint::getStatus)
                .orElseThrow(() -> new IllegalStateException(
                        "Daily ingestion checkpoint disappeared while claiming " + dailyIndex));
        if (status == null || status.isBlank()) {
            throw new IllegalStateException("Daily ingestion checkpoint has no status for " + dailyIndex);
        }
        try {
            return DailyIndexClaim.valueOf(status);
        } catch (IllegalArgumentException ex) {
            throw new IllegalStateException(
                    "Unsupported checkpoint status '" + status + "' for " + dailyIndex, ex);
        }
    }

    @Transactional
    public void completeDailyIndex(String dailyIndex) {
        updateDailyIndexStatus(dailyIndex, DailyIndexClaim.COMPLETED);
    }

    @Transactional
    public void failDailyIndex(String dailyIndex) {
        updateDailyIndexStatus(dailyIndex, DailyIndexClaim.FAILED);
    }

    private void updateDailyIndexStatus(String dailyIndex, DailyIndexClaim newStatus) {
        IngestionCheckpoint checkpoint = checkpointRepository.findByStageAndSourceIndex(stage, dailyIndex)
                .orElseThrow(() -> new IllegalStateException(
                        "No ingestion checkpoint exists for " + dailyIndex));
        if (!DailyIndexClaim.RUNNING.name().equals(checkpoint.getStatus())) {
            throw new IllegalStateException("Cannot mark " + dailyIndex + " as " + newStatus
                    + " because its checkpoint status is " + checkpoint.getStatus());
        }
        checkpoint.setStatus(newStatus.name());
        checkpoint.setUpdatedAt(Instant.now());
        checkpointRepository.save(checkpoint);
        log.info("Marked on-demand ingestion checkpoint for {} as {}", dailyIndex, newStatus);
    }

    @Transactional
    public void update(Instant timestamp) {
        pendingTimestamp = timestamp;
        log.debug("Updated checkpoint to {}", timestamp);
    }

    @Transactional
    public void persistCheckpoints() {
        if (pendingTimestamp == null) {
            return;
        }

        IngestionCheckpoint checkpoint = checkpointRepository
                .findByStageAndSourceIndex(stage, sourceIndex)
                .orElseGet(() -> new IngestionCheckpoint(stage, sourceIndex, pendingTimestamp));
        checkpoint.setLastProcessedTimestamp(pendingTimestamp);
        checkpoint.setStatus("COMPLETED");
        checkpoint.setUpdatedAt(Instant.now());
        checkpointRepository.save(checkpoint);
        log.debug("Persisted checkpoint for stage {} and source {}", stage, sourceIndex);
        pendingTimestamp = null;
    }

    public enum DailyIndexClaim {
        CLAIMED,
        RUNNING,
        COMPLETED,
        FAILED
    }

    public record DailyIndexStatus(String sourceIndex, String status, Instant updatedAt) {}
}
