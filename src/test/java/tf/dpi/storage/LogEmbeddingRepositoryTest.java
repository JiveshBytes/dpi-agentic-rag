package tf.dpi.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;

import tf.dpi.model.SearchResult;
import tf.dpi.retrieval.LogChunkFilters;

class LogEmbeddingRepositoryTest {

    @Test
    void addsOnlyProvidedMetadataFiltersAndUsesCosineDistance() {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        SearchResult expected = new SearchResult(
                UUID.randomUUID(), "auth-api", "ERROR", "ConnectionException", "connection refused",
                Instant.parse("2026-12-01T10:10:00Z"), Instant.parse("2026-12-01T10:10:00Z"),
                "trace-1", "logstash-2026.12.01", 0.91);
        when(jdbc.query(anyString(), any(SqlParameterSource.class), any(RowMapper.class)))
                .thenReturn(List.of(expected));
        LogEmbeddingRepository repository = new LogEmbeddingRepository(jdbc, "test");

        List<SearchResult> results = repository.searchSimilar(
                new float[] {0.1f, 0.2f},
                new LogChunkFilters("auth-api", "ERROR", "ConnectionException", "trace-1",
                        "logstash-2026.12.01", Instant.parse("2026-12-01T10:00:00Z"),
                        Instant.parse("2026-12-01T11:00:00Z")),
                5);

        assertEquals(List.of(expected), results);
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<SqlParameterSource> parameters = ArgumentCaptor.forClass(SqlParameterSource.class);
        verify(jdbc).query(sql.capture(), parameters.capture(), any(RowMapper.class));
        assertTrue(sql.getValue().contains("embedding <=> CAST(:queryVector AS vector)"));
        assertTrue(sql.getValue().contains("stage = :stage"));
        assertTrue(sql.getValue().contains("service_name = :serviceName"));
        assertTrue(sql.getValue().contains("log_level = :logLevel"));
        assertTrue(sql.getValue().contains("error_type = :errorType"));
        assertTrue(sql.getValue().contains("trace_id = :traceId"));
        assertTrue(sql.getValue().contains("source_index = :sourceIndex"));
        assertTrue(sql.getValue().contains("timestamp_end >= :startTime"));
        assertTrue(sql.getValue().contains("timestamp_start <= :endTime"));
        assertEquals("auth-api", parameters.getValue().getValue("serviceName"));
        assertEquals(5, parameters.getValue().getValue("topK"));
    }

    @Test
    void rejectsNonFiniteEmbeddingValues() {
        LogEmbeddingRepository repository =
                new LogEmbeddingRepository(mock(NamedParameterJdbcTemplate.class), "test");

        assertThrows(IllegalStateException.class, () -> repository.searchSimilar(
                new float[] {Float.NaN}, new LogChunkFilters(null, null, null, null, null, null, null), 1));
    }
}
