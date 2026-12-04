package tf.dpi.ingestion;

import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import tf.dpi.chunking.LogChunkingService;
import tf.dpi.embedding.EmbeddingService;
import tf.dpi.masking.LogMaskingService;
import tf.dpi.model.LogChunk;
import tf.dpi.model.LogEntry;

/**
 * Runs a bounded masking, chunking, and embedding pipeline for ingested logs.
 */
@Service
public class LogIngestionService {

    private static final Logger log = LoggerFactory.getLogger(LogIngestionService.class);
    private static final DateTimeFormatter DAILY_INDEX_DATE = DateTimeFormatter.ofPattern("uuuu.MM.dd");

    private final ElasticsearchLogReader logReader;
    private final LogMaskingService maskingService;
    private final LogChunkingService chunkingService;
    private final EmbeddingService embeddingService;
    private final CheckpointService checkpointService;
    private final int batchSize;
    private final int maxInFlightBatches;

    @Autowired
    public LogIngestionService(ElasticsearchLogReader logReader,
                               LogMaskingService maskingService,
                               LogChunkingService chunkingService,
                               EmbeddingService embeddingService,
                               CheckpointService checkpointService,
                               @Value("${mosip.ingestion.batch-size:500}") int batchSize,
                               @Value("${mosip.ingestion.pipeline-max-in-flight:3}") int maxInFlightBatches) {
        if (batchSize < 1 || maxInFlightBatches < 1) {
            throw new IllegalArgumentException("Ingestion batch size and pipeline capacity must be positive.");
        }
        this.logReader = logReader;
        this.maskingService = maskingService;
        this.chunkingService = chunkingService;
        this.embeddingService = embeddingService;
        this.checkpointService = checkpointService;
        this.batchSize = batchSize;
        this.maxInFlightBatches = maxInFlightBatches;
    }

    public void ingestNewLogs() {
        log.info("Ingesting new logs since last checkpoint");
        var checkpoint = checkpointService.getLastTimestamp();
        var logs = logReader.readLogsAfter(checkpoint);
        log.info("Read {} raw logs from Elasticsearch", logs.size());

        if (logs.isEmpty()) {
            return;
        }

        Instant latestTimestamp = logs.stream()
                .map(LogEntry::getTimestamp)
                .filter(timestamp -> timestamp != null)
                .max(Instant::compareTo)
                .orElse(null);

        processLogs(logs);
        if (latestTimestamp != null) {
            checkpointService.update(latestTimestamp);
        }
    }

    public RangeIngestionResult ingestLogsForDateRange(
            LocalDate startDate, LocalDate endDate, String indexPrefix, String timeField) {
        log.info("Ingesting logs from {} through {} using daily indices with prefix {}",
                startDate, endDate, indexPrefix);
        long totalLogsFetched = 0;
        List<String> processedIndices = new ArrayList<>();
        Map<String, String> skippedIndices = new LinkedHashMap<>();
        for (LocalDate date = startDate; !date.isAfter(endDate); date = date.plusDays(1)) {
            String index = indexPrefix + DAILY_INDEX_DATE.format(date);
            CheckpointService.DailyIndexClaim claim = checkpointService.claimDailyIndex(index);
            if (claim != CheckpointService.DailyIndexClaim.CLAIMED) {
                skippedIndices.put(index, claim.name());
                log.info("Skipping on-demand index {} with checkpoint status {}", index, claim);
                continue;
            }

            try {
                long dayLogsFetched;
                try (PipelineRunner pipeline = new PipelineRunner(index, true)) {
                    dayLogsFetched = logReader.streamLogsForDateRange(
                            date, date, indexPrefix, timeField, pipeline::processLogs);
                    pipeline.complete();
                }
                checkpointService.completeDailyIndex(index);
                totalLogsFetched += dayLogsFetched;
                processedIndices.add(index);
            } catch (RuntimeException ex) {
                try {
                    checkpointService.failDailyIndex(index);
                } catch (RuntimeException checkpointFailure) {
                    ex.addSuppressed(checkpointFailure);
                }
                throw ex;
            }
        }
        return new RangeIngestionResult(
                totalLogsFetched, List.copyOf(processedIndices), Map.copyOf(skippedIndices));
    }

    private void processLogs(List<LogEntry> logs) {
        if (logs.isEmpty()) {
            return;
        }
        List<List<LogEntry>> batches = createTraceSafeBatches(logs);
        log.info("Processing {} log entries in {} bounded pipeline batches",
                logs.size(), batches.size());
        runPipeline(batches);
    }

    private void runPipeline(List<List<LogEntry>> batches) {
        try (PipelineRunner pipeline = new PipelineRunner()) {
            pipeline.processBatches(batches);
            pipeline.complete();
        }
    }

    private List<LogChunk> embedSavedChunks(
            List<LogChunk> savedChunks, int batchNumber, int totalBatches, boolean failOnEmbeddingError) {
        if (savedChunks.isEmpty()) {
            return savedChunks;
        }
        try {
            embeddingService.embedBatch(savedChunks);
            log.info("Pipeline batch {}/{} embedded and stored {} chunks",
                    batchNumber, totalBatches, savedChunks.size());
        } catch (RuntimeException ex) {
            log.error("Pipeline batch {}/{} saved {} chunks, but embedding failed. "
                    + "The scheduled embedding job will retry unembedded chunks.",
                    batchNumber, totalBatches, savedChunks.size(), ex);
            if (failOnEmbeddingError) {
                throw new IllegalStateException(
                        "On-demand embedding failed for pipeline batch " + batchNumber + ".", ex);
            }
        }
        return savedChunks;
    }

    private static List<LogChunk> await(CompletableFuture<List<LogChunk>> future) {
        try {
            return future.join();
        } catch (CompletionException ex) {
            Throwable cause = ex.getCause();
            if (cause instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            throw new IllegalStateException("A log ingestion pipeline stage failed.", cause);
        }
    }

    private static void shutdown(ExecutorService executor, boolean succeeded) {
        if (succeeded) {
            executor.shutdown();
        } else {
            executor.shutdownNow();
        }
        try {
            if (!executor.awaitTermination(60, java.util.concurrent.TimeUnit.SECONDS)) {
                log.error("An ingestion pipeline executor did not stop within 60 seconds.");
            }
        } catch (InterruptedException ex) {
            executor.shutdownNow();
            Thread.currentThread().interrupt();
            log.error("Interrupted while stopping an ingestion pipeline executor.", ex);
        }
    }

    private List<List<LogEntry>> createTraceSafeBatches(List<LogEntry> logs) {
        Map<BatchKey, List<LogEntry>> groups = new LinkedHashMap<>();
        for (LogEntry entry : logs) {
            String traceId = entry.getTraceId();
            BatchKey key = traceId == null || traceId.isBlank()
                    ? new BatchKey(null, entry.getServiceName() == null ? "unknown" : entry.getServiceName())
                    : new BatchKey(traceId, null);
            groups.computeIfAbsent(key, ignored -> new ArrayList<>()).add(entry);
        }

        List<List<LogEntry>> batches = new ArrayList<>();
        List<LogEntry> current = new ArrayList<>(batchSize);
        for (List<LogEntry> group : groups.values()) {
            int offset = 0;
            while (offset < group.size()) {
                int available = batchSize - current.size();
                int count = Math.min(available, group.size() - offset);
                current.addAll(group.subList(offset, offset + count));
                offset += count;
                if (current.size() == batchSize) {
                    batches.add(List.copyOf(current));
                    current.clear();
                }
            }
        }
        if (!current.isEmpty()) {
            batches.add(List.copyOf(current));
        }
        return batches;
    }

    private final class PipelineRunner implements AutoCloseable {
        private final String sourceIndex;
        private final boolean failOnEmbeddingError;
        private final ExecutorService maskingExecutor = Executors.newSingleThreadExecutor();
        private final ExecutorService chunkingExecutor = Executors.newSingleThreadExecutor();
        private final ExecutorService storageExecutor = Executors.newSingleThreadExecutor();
        private final ExecutorService embeddingExecutor = Executors.newSingleThreadExecutor();
        private final ArrayDeque<CompletableFuture<List<LogChunk>>> inFlight = new ArrayDeque<>();
        private boolean succeeded;

        private PipelineRunner() {
            this(null, false);
        }

        private PipelineRunner(String sourceIndex, boolean failOnEmbeddingError) {
            this.sourceIndex = sourceIndex;
            this.failOnEmbeddingError = failOnEmbeddingError;
        }

        private void processLogs(List<LogEntry> logs) {
            if (logs.isEmpty()) {
                return;
            }
            processBatches(createTraceSafeBatches(logs));
        }

        private void processBatches(List<List<LogEntry>> batches) {
            try {
                for (int batchIndex = 0; batchIndex < batches.size(); batchIndex++) {
                    List<LogEntry> batch = batches.get(batchIndex);
                    int batchNumber = batchIndex + 1;
                    CompletableFuture<List<LogChunk>> future = CompletableFuture
                            .supplyAsync(() -> {
                                List<LogEntry> masked = maskingService.mask(batch);
                                log.info("Pipeline batch {} masked {} entries", batchNumber, masked.size());
                                return masked;
                            }, maskingExecutor)
                            .thenApplyAsync(masked -> {
                                List<LogChunk> chunks = sourceIndex == null
                                        ? chunkingService.chunk(masked)
                                        : chunkingService.chunk(masked, sourceIndex);
                                log.info("Pipeline batch {} produced {} chunks", batchNumber, chunks.size());
                                return chunks;
                            }, chunkingExecutor)
                            .thenApplyAsync(chunks -> {
                                List<LogChunk> saved = chunkingService.storeChunks(chunks);
                                log.info("Pipeline batch {} saved {} chunks", batchNumber, saved.size());
                                return saved;
                            }, storageExecutor)
                            .thenApplyAsync(saved -> embedSavedChunks(
                                            saved, batchNumber, batches.size(), failOnEmbeddingError),
                                    embeddingExecutor);
                    inFlight.addLast(future);
                    if (inFlight.size() >= maxInFlightBatches) {
                        await(inFlight.removeFirst());
                    }
                }
            } catch (RuntimeException ex) {
                inFlight.forEach(future -> future.cancel(true));
                throw ex;
            }
        }

        private void complete() {
            try {
                while (!inFlight.isEmpty()) {
                    await(inFlight.removeFirst());
                }
                succeeded = true;
            } catch (RuntimeException ex) {
                inFlight.forEach(future -> future.cancel(true));
                throw ex;
            }
        }

        @Override
        public void close() {
            if (!succeeded) {
                inFlight.forEach(future -> future.cancel(true));
            }
            shutdown(maskingExecutor, succeeded);
            shutdown(chunkingExecutor, succeeded);
            shutdown(storageExecutor, succeeded);
            shutdown(embeddingExecutor, succeeded);
        }
    }

    private record BatchKey(String traceId, String serviceName) {}

    public record RangeIngestionResult(
            long logsFetched, List<String> processedIndices, Map<String, String> skippedIndices) {}
}
