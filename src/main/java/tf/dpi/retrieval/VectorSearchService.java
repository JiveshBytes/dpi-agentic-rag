package tf.dpi.retrieval;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import tf.dpi.retrieval.LogChunkFilters;
import tf.dpi.storage.LogEmbeddingRepository;
import tf.dpi.model.SearchResult;

import java.util.List;

/**
 * Service that performs vector similarity search over stored log chunk embeddings using pgvector.
 */
@Service
public class VectorSearchService {

    private final LogEmbeddingRepository embeddingRepository;
    private final int expectedDimensions;

    @Autowired
    public VectorSearchService(
            LogEmbeddingRepository embeddingRepository,
            @Value("${mosip.embedding.dimensions:768}") int expectedDimensions) {
        this.embeddingRepository = embeddingRepository;
        this.expectedDimensions = expectedDimensions;
    }

    public List<SearchResult> search(float[] queryVector, LogChunkFilters filters, int topK) {
        if (queryVector == null || queryVector.length != expectedDimensions) {
            throw new IllegalStateException("Query embedding must contain "
                    + expectedDimensions + " dimensions.");
        }
        if (topK < 1) {
            throw new IllegalArgumentException("topK must be at least one.");
        }
        return embeddingRepository.searchSimilar(queryVector, filters, topK);
    }
}
