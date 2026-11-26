package tf.dpi.ingestion;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

class OnDemandLogIngestionControllerTest {

    @Test
    void mapsDateToItsDailyIndexAndStartsIngestion() {
        LogIngestionService ingestionService = mock(LogIngestionService.class);
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        when(ingestionService.ingestLogsForDate(today, "logstash-" + today.toString().replace('-', '.'),
                "@timestamp")).thenReturn(12);
        OnDemandLogIngestionController controller =
                new OnDemandLogIngestionController(ingestionService, "logstash-", "@timestamp");

        var response = controller.ingest(today);

        assertEquals(today, response.date());
        assertEquals("logstash-" + today.toString().replace('-', '.'), response.index());
        assertEquals(12, response.logsFetched());
        verify(ingestionService).ingestLogsForDate(today, response.index(), "@timestamp");
    }

    @Test
    void acceptsTodayAndTheDateExactlyTwentyNineDaysAgo() {
        LocalDate today = LocalDate.parse("2026-11-26");

        assertDoesNotThrow(() ->
                OnDemandLogIngestionController.validateDate(today, today));
        assertDoesNotThrow(() ->
                OnDemandLogIngestionController.validateDate(today.minusDays(29), today));
    }

    @Test
    void rejectsDatesOutsideTheTwentyNineDayWindow() {
        LocalDate today = LocalDate.parse("2026-11-26");

        ResponseStatusException tooOld = assertThrows(ResponseStatusException.class,
                () -> OnDemandLogIngestionController.validateDate(today.minusDays(30), today));
        ResponseStatusException future = assertThrows(ResponseStatusException.class,
                () -> OnDemandLogIngestionController.validateDate(today.plusDays(1), today));

        assertEquals(HttpStatus.BAD_REQUEST, tooOld.getStatusCode());
        assertEquals(HttpStatus.BAD_REQUEST, future.getStatusCode());
    }
}
