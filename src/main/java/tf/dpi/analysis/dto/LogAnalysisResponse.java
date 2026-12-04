package tf.dpi.analysis.dto;

import java.util.List;
import java.util.UUID;

public record LogAnalysisResponse(
        UUID investigationId,
        String question,
        String status,
        InvestigationReport report,
        List<RetrievedLogEvidence> evidence,
        List<EvidenceReference> evidenceReferences) {
}
