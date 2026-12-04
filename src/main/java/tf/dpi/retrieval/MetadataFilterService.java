package tf.dpi.retrieval;

import org.springframework.stereotype.Service;

import tf.dpi.model.SearchRequest;

import java.time.Instant;

/**
 * Service that builds structured metadata filters (service, trace id, time range,
 * log level) from a retrieval request for use in vector search.
 */
@Service
public class MetadataFilterService {

    public LogChunkFilters buildFilters(SearchRequest request) {
        Instant startTime = request.getStartTime();
        Instant endTime = request.getEndTime();
        if (startTime != null && endTime != null && startTime.isAfter(endTime)) {
            throw new IllegalArgumentException("startTime must be on or before endTime.");
        }
        return new LogChunkFilters(
                request.getServiceName(),
                request.getLogLevel(),
                request.getErrorType(),
                request.getTraceId(),
                request.getSourceIndex(),
                startTime,
                endTime);
    }
}
