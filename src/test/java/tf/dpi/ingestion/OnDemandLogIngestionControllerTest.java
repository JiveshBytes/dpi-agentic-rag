package tf.dpi.ingestion;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

class OnDemandLogIngestionControllerTest {

    @Test
    void mapsInclusiveDateRangeToDailyIndicesAndStartsIngestion() {
        LogIngestionService ingestionService = mock(LogIngestionService.class);
        LocalDate start = LocalDate.parse("2026-11-20");
        LocalDate end = LocalDate.parse("2026-11-23");
        when(ingestionService.ingestLogsForDateRange(start, end, "logstash-", "@timestamp"))
                .thenReturn(new LogIngestionService.RangeIngestionResult(
                        12L, List.of("logstash-2026.11.20"), Map.of("logstash-2026.11.21", "RUNNING")));
        OnDemandLogIngestionController controller =
                new OnDemandLogIngestionController(ingestionService, "logstash-", "@timestamp");

        var response = controller.ingest(null, start, end);

        assertEquals(start, response.startDate());
        assertEquals(end, response.endDate());
        assertEquals(List.of("logstash-2026.11.20", "logstash-2026.11.21",
                "logstash-2026.11.22", "logstash-2026.11.23"), response.indices());
        assertEquals(12, response.logsFetched());
        assertEquals(List.of("logstash-2026.11.20"), response.processedIndices());
        assertEquals(Map.of("logstash-2026.11.21", "RUNNING"), response.skippedIndices());
        verify(ingestionService).ingestLogsForDateRange(start, end, "logstash-", "@timestamp");
    }

    @Test
    void keepsSingleDateRequestCompatible() {
        LogIngestionService ingestionService = mock(LogIngestionService.class);
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        when(ingestionService.ingestLogsForDateRange(today, today, "logstash-", "@timestamp"))
                .thenReturn(new LogIngestionService.RangeIngestionResult(0L, List.of(), Map.of()));
        OnDemandLogIngestionController controller =
                new OnDemandLogIngestionController(ingestionService, "logstash-", "@timestamp");

        var response = controller.ingest(today, null, null);

        assertEquals(today, response.startDate());
        assertEquals(today, response.endDate());
        verify(ingestionService).ingestLogsForDateRange(today, today, "logstash-", "@timestamp");
    }

    @Test
    void acceptsTodayAndTheDateExactlyTwentyNineDaysAgo() {
        LocalDate today = LocalDate.parse("2026-11-26");

        assertDoesNotThrow(() ->
                OnDemandLogIngestionController.validateDateRange(today, today, today));
        assertDoesNotThrow(() ->
                OnDemandLogIngestionController.validateDateRange(today.minusDays(29), today, today));
    }

    @Test
    void rejectsRangesOutsideTheTwentyNineDayWindowOrInReverseOrder() {
        LocalDate today = LocalDate.parse("2026-11-26");

        ResponseStatusException tooOld = assertThrows(ResponseStatusException.class,
                () -> OnDemandLogIngestionController.validateDateRange(
                        today.minusDays(30), today.minusDays(30), today));
        ResponseStatusException future = assertThrows(ResponseStatusException.class,
                () -> OnDemandLogIngestionController.validateDateRange(today, today.plusDays(1), today));
        ResponseStatusException reversed = assertThrows(ResponseStatusException.class,
                () -> OnDemandLogIngestionController.validateDateRange(today, today.minusDays(1), today));

        assertEquals(HttpStatus.BAD_REQUEST, tooOld.getStatusCode());
        assertEquals(HttpStatus.BAD_REQUEST, future.getStatusCode());
        assertEquals(HttpStatus.BAD_REQUEST, reversed.getStatusCode());
    }
}
