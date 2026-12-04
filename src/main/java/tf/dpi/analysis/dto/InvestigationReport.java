package tf.dpi.analysis.dto;

import java.io.Serializable;
import java.util.List;
import java.util.UUID;

public record InvestigationReport(
        String incidentSummary,
        List<UUID> incidentSummaryEvidenceIds,
        List<EvidenceClaim> observedFacts,
        List<String> affectedServices,
        List<EvidenceClaim> relevantLogEvents,
        List<EvidenceClaim> errorPatterns,
        List<EvidenceClaim> possibleRootCauses,
        List<EvidenceClaim> recommendedActions,
        EvidenceStrength evidenceStrength,
        String evidenceStrengthRationale,
        List<UUID> evidenceStrengthEvidenceIds,
        String engineerValidationStatus) implements Serializable {

    public enum EvidenceStrength implements Serializable {
        INSUFFICIENT,
        LOW,
        MEDIUM,
        HIGH
    }

    public record EvidenceClaim(String claim, List<UUID> evidenceChunkIds)
            implements Serializable {
    }
}
