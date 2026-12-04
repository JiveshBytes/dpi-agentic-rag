package tf.dpi.ingestion;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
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
    private final CheckpointService checkpointService;
    private final String indexPrefix;
    private final String timeField;

    public OnDemandLogIngestionController(
            LogIngestionService ingestionService,
            CheckpointService checkpointService,
            @Value("${mosip.elasticsearch.daily-index-prefix:logstash-}") String indexPrefix,
            @Value("${mosip.elasticsearch.daily-time-field:@timestamp}") String timeField) {
        this.ingestionService = ingestionService;
        this.checkpointService = checkpointService;
        this.indexPrefix = indexPrefix;
        this.timeField = timeField;
    }

    @GetMapping("/ingest/checkpoints")
    public List<CheckpointService.DailyIndexStatus> listDailyIndexStatuses() {
        return checkpointService.getDailyIndexStatuses(indexPrefix);
    }

    @PostMapping("/ingest")
    public IngestionResponse ingest(
            @RequestParam(name = "date", required = false) LocalDate date,
            @RequestParam(name = "startDate", required = false) LocalDate startDate,
            @RequestParam(name = "endDate", required = false) LocalDate endDate) {
        if (date != null && (startDate != null || endDate != null)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Use either date or startDate/endDate, not both.");
        }
        if (date != null) {
            startDate = date;
            endDate = date;
        } else if (startDate == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Provide date or startDate (and optionally endDate).");
        } else if (endDate == null) {
            endDate = startDate;
        }

        validateDateRange(startDate, endDate, LocalDate.now(ZoneOffset.UTC));
        List<String> indices = dailyIndices(startDate, endDate, indexPrefix);
        LogIngestionService.RangeIngestionResult result =
                ingestionService.ingestLogsForDateRange(startDate, endDate, indexPrefix, timeField);
        return new IngestionResponse(startDate, endDate, indices, result.logsFetched(),
                result.processedIndices(), result.skippedIndices());
    }

    static void validateDateRange(LocalDate startDate, LocalDate endDate, LocalDate today) {
        LocalDate earliestAllowed = today.minusDays(29);
        if (startDate.isAfter(endDate)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "startDate must be on or before endDate.");
        }
        if (startDate.isBefore(earliestAllowed) || endDate.isAfter(today)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Dates must be between " + earliestAllowed + " and " + today + " (UTC).");
        }
    }

    private static List<String> dailyIndices(LocalDate startDate, LocalDate endDate, String prefix) {
        return startDate.datesUntil(endDate.plusDays(1))
                .map(date -> prefix + INDEX_DATE.format(date))
                .collect(Collectors.toList());
    }

    public record IngestionResponse(LocalDate startDate, LocalDate endDate,
                                    List<String> indices, long logsFetched,
                                    List<String> processedIndices, Map<String, String> skippedIndices) {}
}
