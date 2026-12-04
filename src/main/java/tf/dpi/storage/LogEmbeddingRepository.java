package tf.dpi.storage;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import tf.dpi.model.SearchResult;
import tf.dpi.retrieval.LogChunkFilters;

@Repository
public class LogEmbeddingRepository {

    private final NamedParameterJdbcTemplate jdbcTemplate;
    private final String stage;

    public LogEmbeddingRepository(
            NamedParameterJdbcTemplate jdbcTemplate,
            @Value("${mosip.stage:local}") String stage) {
        this.jdbcTemplate = jdbcTemplate;
        this.stage = stage;
    }

    public List<SearchResult> searchSimilar(float[] queryVector, LogChunkFilters filters, int topK) {
        String vector = vectorLiteral(queryVector);
        StringBuilder sql = new StringBuilder("""
                SELECT id, service_name, log_level, error_type, chunk_text,
                       timestamp_start, timestamp_end, trace_id, source_index,
                       1 - (embedding <=> CAST(:queryVector AS vector)) AS similarity_score
                FROM log_chunks
                WHERE stage = :stage AND embedding IS NOT NULL
                """);
        MapSqlParameterSource parameters = new MapSqlParameterSource()
                .addValue("stage", stage)
                .addValue("queryVector", vector)
                .addValue("topK", topK);

        addFilter(sql, parameters, "service_name", "serviceName", filters.serviceName());
        addFilter(sql, parameters, "log_level", "logLevel", filters.logLevel());
        addFilter(sql, parameters, "error_type", "errorType", filters.errorType());
        addFilter(sql, parameters, "trace_id", "traceId", filters.traceId());
        addFilter(sql, parameters, "source_index", "sourceIndex", filters.sourceIndex());
        if (filters.startTime() != null) {
            sql.append(" AND timestamp_end >= :startTime");
            parameters.addValue("startTime", Timestamp.from(filters.startTime()));
        }
        if (filters.endTime() != null) {
            sql.append(" AND timestamp_start <= :endTime");
            parameters.addValue("endTime", Timestamp.from(filters.endTime()));
        }
        sql.append("""
                 ORDER BY embedding <=> CAST(:queryVector AS vector)
                 LIMIT :topK
                """);

        return jdbcTemplate.query(sql.toString(), parameters, new SearchResultRowMapper());
    }

    private static void addFilter(
            StringBuilder sql, MapSqlParameterSource parameters,
            String column, String parameter, String value) {
        if (value != null && !value.isBlank()) {
            sql.append(" AND ").append(column).append(" = :").append(parameter);
            parameters.addValue(parameter, value);
        }
    }

    private static String vectorLiteral(float[] vector) {
        if (vector == null || vector.length == 0) {
            throw new IllegalStateException("A non-empty query embedding is required.");
        }
        StringBuilder literal = new StringBuilder("[");
        for (int i = 0; i < vector.length; i++) {
            if (!Float.isFinite(vector[i])) {
                throw new IllegalStateException("Query embedding contains a non-finite value.");
            }
            if (i > 0) {
                literal.append(',');
            }
            literal.append(vector[i]);
        }
        return literal.append(']').toString();
    }

    private static final class SearchResultRowMapper implements RowMapper<SearchResult> {
        @Override
        public SearchResult mapRow(ResultSet resultSet, int rowNum) throws SQLException {
            return new SearchResult(
                    resultSet.getObject("id", UUID.class),
                    resultSet.getString("service_name"),
                    resultSet.getString("log_level"),
                    resultSet.getString("error_type"),
                    resultSet.getString("chunk_text"),
                    instant(resultSet, "timestamp_start"),
                    instant(resultSet, "timestamp_end"),
                    resultSet.getString("trace_id"),
                    resultSet.getString("source_index"),
                    resultSet.getDouble("similarity_score"));
        }

        private static Instant instant(ResultSet resultSet, String column) throws SQLException {
            var value = resultSet.getTimestamp(column);
            return value == null ? null : value.toInstant();
        }
    }
}
