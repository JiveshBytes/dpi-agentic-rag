package tf.dpi.analysis.dto;

import java.io.Serializable;
import java.time.Instant;
import java.util.UUID;

public record RetrievedLogEvidence(
        UUID chunkId,
        String serviceName,
        String logLevel,
        String errorType,
        String chunkText,
        Instant timestampStart,
        Instant timestampEnd,
        String traceId,
        String sourceIndex,
        double similarityScore) implements Serializable {
}
