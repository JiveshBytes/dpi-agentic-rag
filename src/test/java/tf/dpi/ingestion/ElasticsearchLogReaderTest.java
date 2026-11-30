package tf.dpi.ingestion;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.doAnswer;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

class ElasticsearchLogReaderTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void mapsKibanaSourceFieldsIntoLogEntry() throws Exception {
        KibanaProxyClient kibana = org.mockito.Mockito.mock(KibanaProxyClient.class);
        Instant start = Instant.parse("2026-11-17T00:00:00Z");
        JsonNode source = objectMapper.readTree("""
                {
                  "@timestamp": "2026-11-17T00:00:01Z",
                  "message": "request failed",
                  "log": {"level": "ERROR"},
                  "service": {"name": "gateway"},
                  "trace": {"id": "trace-1"},
                  "span": {"id": "span-1"}
                }
                """);
        when(kibana.fetchLogs(eq("mosip-logs"), eq("@timestamp"), eq(start),
                any(Instant.class), eq(""), eq(200)))
                .thenReturn(List.of(source));
        ElasticsearchLogReader reader =
                new ElasticsearchLogReader(kibana, objectMapper, "mosip-logs", "@timestamp", "", 200);

        var result = reader.readLogsAfter(start);

        assertEquals(1, result.size());
        assertEquals("trace-1", result.get(0).getTraceId());
        assertEquals("span-1", result.get(0).getSpanId());
        assertEquals("gateway", result.get(0).getServiceName());
        assertEquals("ERROR", result.get(0).getLogLevel());
        assertEquals("request failed", result.get(0).getMessage());
        assertEquals(Instant.parse("2026-11-17T00:00:01Z"), result.get(0).getTimestamp());
        verify(kibana).fetchLogs(eq("mosip-logs"), eq("@timestamp"), eq(start),
                any(Instant.class), eq(""), eq(200));
    }

    @Test
    void serializesSourceWhenDocumentHasNoMessageField() throws Exception {
        KibanaProxyClient kibana = org.mockito.Mockito.mock(KibanaProxyClient.class);
        Instant start = Instant.parse("2026-11-17T00:00:00Z");
        JsonNode source = objectMapper.readTree("""
                {"@timestamp":"2026-11-17T00:00:01Z","level":"INFO","appName":"print"}
                """);
        when(kibana.fetchLogs(eq("mosip-logs"), eq("@timestamp"), eq(start),
                any(Instant.class), eq(""), eq(200)))
                .thenReturn(List.of(source));
        ElasticsearchLogReader reader =
                new ElasticsearchLogReader(kibana, objectMapper, "mosip-logs", "@timestamp", "", 200);

        var result = reader.readLogsAfter(start);

        assertEquals(1, result.size());
        assertEquals("print", result.get(0).getServiceName());
        assertEquals(source.toString(), result.get(0).getMessage());
    }

    @Test
    void readsDateFromTheRequestedDailyIndexUsingUtcDayBounds() throws Exception {
        KibanaProxyClient kibana = org.mockito.Mockito.mock(KibanaProxyClient.class);
        Instant start = Instant.parse("2026-11-20T00:00:00Z");
        Instant end = Instant.parse("2026-11-21T00:00:00Z");
        JsonNode source = objectMapper.readTree("""
                {"@timestamp":"2026-11-20T23:59:59Z","message":"daily log"}
                """);
        when(kibana.fetchLogs("logstash-2026.11.20", "@timestamp", start, end, "", 200))
                .thenReturn(List.of(source));
        ElasticsearchLogReader reader =
                new ElasticsearchLogReader(kibana, objectMapper, "unused", "unused", "", 200);

        var result = reader.readLogsForDate(
                LocalDate.parse("2026-11-20"), "logstash-2026.11.20", "@timestamp");

        assertEquals(1, result.size());
        assertEquals(Instant.parse("2026-11-20T23:59:59Z"), result.get(0).getTimestamp());
        verify(kibana).fetchLogs("logstash-2026.11.20", "@timestamp", start, end, "", 200);
    }

    @Test
    void streamsInclusiveDateRangeAcrossDailyIndices() throws Exception {
        KibanaProxyClient kibana = org.mockito.Mockito.mock(KibanaProxyClient.class);
        JsonNode source = objectMapper.readTree("""
                {"@timestamp":"2026-11-21T12:00:00Z","message":"range log"}
                """);
        doAnswer(invocation -> {
            java.util.function.Consumer<List<JsonNode>> consumer = invocation.getArgument(6);
            consumer.accept(List.of(source));
            return null;
        }).when(kibana).streamLogsWithScroll(
                eq("logstash-2026.11.20,logstash-2026.11.21"),
                eq("@timestamp"),
                eq(Instant.parse("2026-11-20T00:00:00Z")),
                eq(Instant.parse("2026-11-22T00:00:00Z")),
                eq(""), eq(200), any());
        ElasticsearchLogReader reader =
                new ElasticsearchLogReader(kibana, objectMapper, "unused", "unused", "", 200);
        List<tf.dpi.model.LogEntry> entries = new java.util.ArrayList<>();

        long count = reader.streamLogsForDateRange(
                LocalDate.parse("2026-11-20"), LocalDate.parse("2026-11-21"),
                "logstash-", "@timestamp", entries::addAll);

        assertEquals(1L, count);
        assertEquals(1, entries.size());
        assertEquals("range log", entries.get(0).getMessage());
    }
}
