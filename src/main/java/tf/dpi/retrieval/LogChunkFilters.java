package tf.dpi.retrieval;

import java.time.Instant;

public record LogChunkFilters(
        String serviceName,
        String logLevel,
        String errorType,
        String traceId,
        String sourceIndex,
        Instant startTime,
        Instant endTime) {
}
