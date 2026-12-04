package tf.dpi.model;

import java.time.Instant;
import java.util.UUID;

/**
 * Result object returned from a log retrieval operation.
 */
public class SearchResult {

    private UUID chunkId;
    private String traceId;
    private String serviceName;
    private String logLevel;
    private String errorType;
    private String chunkText;
    private Instant timestampStart;
    private Instant timestampEnd;
    private String sourceIndex;
    private Double similarityScore;

    public SearchResult() {}

    public SearchResult(UUID chunkId, String serviceName, String logLevel, String errorType,
                        String chunkText, Instant timestampStart, Instant timestampEnd,
                        String traceId, String sourceIndex, Double similarityScore) {
        this.chunkId = chunkId;
        this.serviceName = serviceName;
        this.logLevel = logLevel;
        this.errorType = errorType;
        this.chunkText = chunkText;
        this.timestampStart = timestampStart;
        this.timestampEnd = timestampEnd;
        this.traceId = traceId;
        this.sourceIndex = sourceIndex;
        this.similarityScore = similarityScore;
    }

    public UUID getChunkId() { return chunkId; }
    public void setChunkId(UUID chunkId) { this.chunkId = chunkId; }
    public String getTraceId() { return traceId; }
    public void setTraceId(String traceId) { this.traceId = traceId; }
    public String getServiceName() { return serviceName; }
    public void setServiceName(String serviceName) { this.serviceName = serviceName; }
    public String getLogLevel() { return logLevel; }
    public void setLogLevel(String logLevel) { this.logLevel = logLevel; }
    public String getErrorType() { return errorType; }
    public void setErrorType(String errorType) { this.errorType = errorType; }
    public String getChunkText() { return chunkText; }
    public void setChunkText(String chunkText) { this.chunkText = chunkText; }
    public Instant getTimestampStart() { return timestampStart; }
    public void setTimestampStart(Instant timestampStart) { this.timestampStart = timestampStart; }
    public Instant getTimestampEnd() { return timestampEnd; }
    public void setTimestampEnd(Instant timestampEnd) { this.timestampEnd = timestampEnd; }
    public String getSourceIndex() { return sourceIndex; }
    public void setSourceIndex(String sourceIndex) { this.sourceIndex = sourceIndex; }
    public Double getSimilarityScore() { return similarityScore; }
    public void setSimilarityScore(Double similarityScore) { this.similarityScore = similarityScore; }
}
