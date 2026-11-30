package tf.dpi.ingestion;

import java.io.IOException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import tf.dpi.model.LogEntry;

/**
 * Reader adapter that queries Elasticsearch for MOSIP log entries newer than a given point in time.
 */
@Component
public class ElasticsearchLogReader {

    private static final Logger log = LoggerFactory.getLogger(ElasticsearchLogReader.class);
    private static final DateTimeFormatter DAILY_INDEX_DATE = DateTimeFormatter.ofPattern("uuuu.MM.dd");

    private final KibanaProxyClient kibana;
    private final ObjectMapper objectMapper;
    private final String index;
    private final String timeField;
    private final String query;
    private final int pageSize;

    public ElasticsearchLogReader(
            KibanaProxyClient kibana,
            ObjectMapper objectMapper,
            @Value("${mosip.elasticsearch.index:niraqa1.ida.auth_transaction}") String index,
            @Value("${mosip.elasticsearch.time-field:cr_dtimes}") String timeField,
            @Value("${mosip.elasticsearch.query:}") String query,
            @Value("${mosip.elasticsearch.page-size:500}") int pageSize) {
        this.kibana = kibana;
        this.objectMapper = objectMapper;
        this.index = index;
        this.timeField = timeField;
        this.query = query;
        this.pageSize = pageSize;
    }

    public List<LogEntry> readLogsAfter(Instant since) {
        Instant start = since == null ? Instant.EPOCH : since;
        Instant end = Instant.now();
        if (!start.isBefore(end)) {
            return List.of();
        }
        return readLogs(index, timeField, start, end);
    }

    public List<LogEntry> readLogs(String index, String timeField, Instant start, Instant end) {
        log.debug("Reading logs from index {} between {} and {}", index, start, end);
        if (start == null || end == null || !start.isBefore(end)) {
            throw new IllegalArgumentException("Log fetch start must be before its end.");
        }
        try {
            List<JsonNode> sources = kibana.fetchLogs(index, timeField, start, end, query, pageSize);
            List<LogEntry> entries = sources.stream()
                    .map(this::toLogEntry)
                    .filter(entry -> entry != null)
                    .toList();
            log.info("Mapped {} Kibana documents to log entries", entries.size());
            return entries;
        } catch (IOException ex) {
            throw new IllegalStateException("Could not read logs from Kibana for index pattern " + index, ex);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while reading logs from Kibana.", ex);
        }
    }

    public List<LogEntry> readLogsForDate(LocalDate date, String index, String timeField) {
        Instant start = date.atStartOfDay(ZoneOffset.UTC).toInstant();
        Instant end = date.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant();
        return readLogs(index, timeField, start, end);
    }

    public long streamLogsForDateRange(
            LocalDate startDate,
            LocalDate endDate,
            String indexPrefix,
            String timeField,
            Consumer<List<LogEntry>> pageConsumer) {
        if (startDate == null || endDate == null || endDate.isBefore(startDate)) {
            throw new IllegalArgumentException("Log fetch end date must be on or after its start date.");
        }
        if (indexPrefix == null || indexPrefix.isBlank()) {
            throw new IllegalArgumentException("Daily Elasticsearch index prefix must not be blank.");
        }

        String indices = startDate.datesUntil(endDate.plusDays(1))
                .map(date -> indexPrefix + DAILY_INDEX_DATE.format(date))
                .collect(java.util.stream.Collectors.joining(","));
        Instant start = startDate.atStartOfDay(ZoneOffset.UTC).toInstant();
        Instant end = endDate.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant();
        long[] count = {0};
        try {
            kibana.streamLogsWithScroll(indices, timeField, start, end, query, pageSize, sources -> {
                List<LogEntry> entries = sources.stream()
                        .map(this::toLogEntry)
                        .filter(entry -> entry != null)
                        .toList();
                if (!entries.isEmpty()) {
                    long previousCount = count[0];
                    count[0] += entries.size();
                    pageConsumer.accept(entries);
                    if (count[0] / 50_000 > previousCount / 50_000) {
                        log.info("Mapped and queued {} log entries from daily indices", count[0]);
                    }
                }
            });
            log.info("Mapped {} Kibana documents to log entries across indices {}", count[0], indices);
            return count[0];
        } catch (IOException ex) {
            throw new IllegalStateException("Could not read logs from Kibana for indices " + indices, ex);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while reading logs from Kibana.", ex);
        }
    }

    private LogEntry toLogEntry(JsonNode source) {
        JsonNode timestampNode = field(source, timeField, "@timestamp", "timestamp", "timestamp");
        Instant timestamp = toInstant(timestampNode);
        if (timestamp == null) {
            log.warn("Skipping Kibana log document without a parseable '{}' timestamp", timeField);
            return null;
        }

        JsonNode messageNode = field(source, "message", "log", "msg", "error.message");
        String message = text(messageNode);
        if (message == null || message.isBlank()) {
            try {
                message = objectMapper.writeValueAsString(source);
            } catch (IOException ex) {
                throw new IllegalStateException("Could not serialize a Kibana log document.", ex);
            }
        }

        Map<String, Object> metadata = objectMapper.convertValue(
                source, new TypeReference<LinkedHashMap<String, Object>>() { });
        return new LogEntry(
                text(field(source, "trace.id", "traceId", "trace_id")),
                text(field(source, "span.id", "spanId", "span_id")),
                text(field(source, "service.name", "serviceName", "appName", "app_name")),
                text(field(source, "log.level", "level", "severity", "level_name")),
                timestamp,
                message,
                text(field(source, "log.file.path", "source.file.name", "sourceFile")),
                integer(field(source, "log.file.line", "source.line", "lineNumber")),
                metadata);
    }

    private static JsonNode field(JsonNode source, String... names) {
        for (String name : names) {
            JsonNode value = source.get(name);
            if (value == null) {
                value = source;
                for (String part : name.split("\\.")) {
                    value = value == null ? null : value.get(part);
                }
            }
            if (value != null && !value.isNull()) {
                return value;
            }
        }
        return null;
    }

    private static String text(JsonNode value) {
        return value == null || value.isNull() ? null : value.asText();
    }

    private static Integer integer(JsonNode value) {
        if (value == null || value.isNull() || !value.canConvertToInt()) {
            return null;
        }
        return value.intValue();
    }

    private static Instant toInstant(JsonNode value) {
        if (value == null || value.isNull()) {
            return null;
        }
        if (value.isNumber()) {
            return Instant.ofEpochMilli(value.longValue());
        }
        try {
            return Instant.parse(value.asText());
        } catch (java.time.format.DateTimeParseException ex) {
            log.warn("Skipping Kibana timestamp that is not ISO-8601: {}", value.asText());
            return null;
        }
    }
}
