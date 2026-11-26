package tf.dpi.ingestion;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/logs")
public class OnDemandLogIngestionController {

    private static final DateTimeFormatter INDEX_DATE = DateTimeFormatter.ofPattern("uuuu.MM.dd");

    private final LogIngestionService ingestionService;
    private final String indexPrefix;
    private final String timeField;

    public OnDemandLogIngestionController(
            LogIngestionService ingestionService,
            @Value("${mosip.elasticsearch.daily-index-prefix:logstash-}") String indexPrefix,
            @Value("${mosip.elasticsearch.daily-time-field:@timestamp}") String timeField) {
        this.ingestionService = ingestionService;
        this.indexPrefix = indexPrefix;
        this.timeField = timeField;
    }

    @PostMapping("/ingest")
    public IngestionResponse ingest(@RequestParam LocalDate date) {
        validateDate(date, LocalDate.now(ZoneOffset.UTC));
        String index = indexPrefix + INDEX_DATE.format(date);
        int fetched = ingestionService.ingestLogsForDate(date, index, timeField);
        return new IngestionResponse(date, index, fetched);
    }

    static void validateDate(LocalDate date, LocalDate today) {
        LocalDate earliestAllowed = today.minusDays(29);
        if (date.isBefore(earliestAllowed) || date.isAfter(today)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Date must be between " + earliestAllowed + " and " + today + " (UTC).");
        }
    }

    public record IngestionResponse(LocalDate date, String index, int logsFetched) {}
}
