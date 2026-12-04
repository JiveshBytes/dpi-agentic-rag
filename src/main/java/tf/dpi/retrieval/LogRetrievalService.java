package tf.dpi.retrieval;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import tf.dpi.embedding.EmbeddingModel;
import tf.dpi.model.SearchRequest;
import tf.dpi.model.SearchResult;

import java.util.List;

/**
 * Service that coordinates retrieval: applies metadata filters, runs vector search,
 * and returns ranked results to the caller.
 */
@Service
public class LogRetrievalService {

    private static final Logger log = LoggerFactory.getLogger(LogRetrievalService.class);

    private final EmbeddingModel embeddingModel;
    private final VectorSearchService vectorSearchService;
    private final MetadataFilterService metadataFilterService;
    private final int maxTopK;

    @Autowired
    public LogRetrievalService(
            EmbeddingModel embeddingModel,
            VectorSearchService vectorSearchService,
            MetadataFilterService metadataFilterService,
            @Value("${mosip.rag.max-top-k:20}") int maxTopK) {
        this.embeddingModel = embeddingModel;
        this.vectorSearchService = vectorSearchService;
        this.metadataFilterService = metadataFilterService;
        this.maxTopK = maxTopK;
    }

    public List<SearchResult> retrieve(SearchRequest request) {
        if (request == null || request.getQueryText() == null || request.getQueryText().isBlank()) {
            throw new IllegalArgumentException("A non-empty question is required for log retrieval.");
        }
        if (request.getTopK() < 1 || request.getTopK() > maxTopK) {
            throw new IllegalArgumentException("topK must be between 1 and " + maxTopK + ".");
        }
        log.info("Retrieving evidence for a question with topK={}", request.getTopK());
        float[] queryVector = embeddingModel.embed(request.getQueryText());
        var filters = metadataFilterService.buildFilters(request);
        return vectorSearchService.search(queryVector, filters, request.getTopK());
    }
}
