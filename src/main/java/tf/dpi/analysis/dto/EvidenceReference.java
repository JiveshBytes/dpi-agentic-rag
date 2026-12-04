package tf.dpi.analysis.dto;

import java.time.Instant;
import java.util.UUID;

public record EvidenceReference(
        UUID chunkId,
        String sourceIndex,
        Instant timestampStart,
        Instant timestampEnd) {
}
