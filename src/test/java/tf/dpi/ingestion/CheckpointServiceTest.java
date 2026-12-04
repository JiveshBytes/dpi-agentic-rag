package tf.dpi.ingestion;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import tf.dpi.model.IngestionCheckpoint;
import tf.dpi.storage.CheckpointRepository;

class CheckpointServiceTest {

    @Test
    void listsCurrentStageDailyIndexStatusesFromRepository() {
        CheckpointRepository repository = mock(CheckpointRepository.class);
        IngestionCheckpoint checkpoint =
                new IngestionCheckpoint("local", "logstash-2026.11.22", null);
        checkpoint.setStatus("FAILED");
        Instant updatedAt = Instant.parse("2026-11-30T09:00:00Z");
        checkpoint.setUpdatedAt(updatedAt);
        when(repository.findAllByStageAndSourceIndexStartingWithOrderBySourceIndexAsc(
                "local", "logstash-"))
                .thenReturn(List.of(checkpoint));
        CheckpointService service = new CheckpointService(repository, "local", "scheduled-index");

        List<CheckpointService.DailyIndexStatus> statuses =
                service.getDailyIndexStatuses("logstash-");

        assertEquals(List.of(new CheckpointService.DailyIndexStatus(
                "logstash-2026.11.22", "FAILED", updatedAt)), statuses);
        verify(repository).findAllByStageAndSourceIndexStartingWithOrderBySourceIndexAsc(
                "local", "logstash-");
    }

    @Test
    void atomicallyClaimsANewDailyIndex() {
        CheckpointRepository repository = org.mockito.Mockito.mock(CheckpointRepository.class);
        when(repository.claimIfAbsent(any(), eq("local"), eq("logstash-2026.11.20"), any()))
                .thenReturn(1);
        CheckpointService service = new CheckpointService(repository, "local", "scheduled-index");

        assertEquals(CheckpointService.DailyIndexClaim.CLAIMED,
                service.claimDailyIndex("logstash-2026.11.20"));

        verify(repository, never()).findByStageAndSourceIndex("local", "logstash-2026.11.20");
    }

    @Test
    void reportsExistingDailyIndexStatusInsteadOfClaimingItAgain() {
        CheckpointRepository repository = org.mockito.Mockito.mock(CheckpointRepository.class);
        IngestionCheckpoint checkpoint =
                new IngestionCheckpoint("local", "logstash-2026.11.20", null);
        checkpoint.setStatus("COMPLETED");
        when(repository.claimIfAbsent(any(), eq("local"), eq("logstash-2026.11.20"), any()))
                .thenReturn(0);
        when(repository.findByStageAndSourceIndex("local", "logstash-2026.11.20"))
                .thenReturn(Optional.of(checkpoint));
        CheckpointService service = new CheckpointService(repository, "local", "scheduled-index");

        assertEquals(CheckpointService.DailyIndexClaim.COMPLETED,
                service.claimDailyIndex("logstash-2026.11.20"));
    }

    @Test
    void onlyCompletesAnIndexClaimedAsRunning() {
        CheckpointRepository repository = org.mockito.Mockito.mock(CheckpointRepository.class);
        IngestionCheckpoint checkpoint =
                new IngestionCheckpoint("local", "logstash-2026.11.20", null);
        checkpoint.setStatus("RUNNING");
        when(repository.findByStageAndSourceIndex("local", "logstash-2026.11.20"))
                .thenReturn(Optional.of(checkpoint));
        CheckpointService service = new CheckpointService(repository, "local", "scheduled-index");

        service.completeDailyIndex("logstash-2026.11.20");

        assertEquals("COMPLETED", checkpoint.getStatus());
        verify(repository).save(checkpoint);
    }

    @Test
    void rejectsUnknownStatusInsteadOfTreatingItAsClaimable() {
        CheckpointRepository repository = org.mockito.Mockito.mock(CheckpointRepository.class);
        IngestionCheckpoint checkpoint =
                new IngestionCheckpoint("local", "logstash-2026.11.20", Instant.EPOCH);
        checkpoint.setStatus("UNKNOWN");
        when(repository.claimIfAbsent(any(), eq("local"), eq("logstash-2026.11.20"), any()))
                .thenReturn(0);
        when(repository.findByStageAndSourceIndex("local", "logstash-2026.11.20"))
                .thenReturn(Optional.of(checkpoint));
        CheckpointService service = new CheckpointService(repository, "local", "scheduled-index");

        assertThrows(IllegalStateException.class, () -> service.claimDailyIndex("logstash-2026.11.20"));
    }
}
