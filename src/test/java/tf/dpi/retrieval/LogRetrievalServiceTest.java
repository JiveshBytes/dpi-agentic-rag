package tf.dpi.retrieval;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;

import tf.dpi.embedding.EmbeddingModel;
import tf.dpi.model.SearchRequest;
import tf.dpi.model.SearchResult;

class LogRetrievalServiceTest {

    @Test
    void embedsQuestionAndPassesMetadataFiltersToVectorSearch() {
        EmbeddingModel embeddingModel = mock(EmbeddingModel.class);
        VectorSearchService vectorSearch = mock(VectorSearchService.class);
        MetadataFilterService metadataFilters = new MetadataFilterService();
        SearchRequest request = new SearchRequest();
        request.setQueryText("database connection refused");
        request.setServiceName("auth-api");
        request.setLogLevel("ERROR");
        request.setErrorType("ConnectionException");
        request.setTraceId("trace-1");
        request.setSourceIndex("logstash-2026.12.01");
        request.setStartTime(Instant.parse("2026-12-01T10:00:00Z"));
        request.setEndTime(Instant.parse("2026-12-01T11:00:00Z"));
        request.setTopK(3);
        float[] vector = {0.1f, 0.2f};
        when(embeddingModel.embed("database connection refused")).thenReturn(vector);

        LogRetrievalService service =
                new LogRetrievalService(embeddingModel, vectorSearch, metadataFilters, 20);
        service.retrieve(request);

        verify(vectorSearch).search(eq(vector), eq(new LogChunkFilters(
                "auth-api", "ERROR", "ConnectionException", "trace-1", "logstash-2026.12.01",
                request.getStartTime(), request.getEndTime())), eq(3));
    }

    @Test
    void rejectsQuestionWithoutTextBeforeEmbedding() {
        EmbeddingModel embeddingModel = mock(EmbeddingModel.class);
        LogRetrievalService service = new LogRetrievalService(
                embeddingModel, mock(VectorSearchService.class), new MetadataFilterService(), 20);

        SearchRequest request = new SearchRequest();
        request.setQueryText(" ");

        assertThrows(IllegalArgumentException.class, () -> service.retrieve(request));
    }
}
