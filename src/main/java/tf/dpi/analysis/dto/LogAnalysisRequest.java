package tf.dpi.analysis.dto;

import java.io.Serializable;
import java.time.Instant;

public record LogAnalysisRequest(
        String question,
        String serviceName,
        String logLevel,
        String errorType,
        String traceId,
        String sourceIndex,
        Instant startTime,
        Instant endTime,
        Integer topK) implements Serializable {
}
