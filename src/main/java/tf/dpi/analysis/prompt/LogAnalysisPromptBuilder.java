package tf.dpi.analysis.prompt;

import java.util.List;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

import tf.dpi.analysis.dto.RetrievedLogEvidence;

@Component
public class LogAnalysisPromptBuilder {

    private final ObjectMapper objectMapper;

    public LogAnalysisPromptBuilder(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public String systemPrompt() {
        return """
                You are an evidence-grounded MOSIP log investigation assistant.
                Use only the retrieved log evidence provided by the user. Do not invent log
                entries, timestamps, services, trace IDs, chunk IDs, or causes. Distinguish
                observed facts from hypotheses. A possible root cause is not confirmed unless
                the evidence proves it; phrase uncertain causes as hypotheses. If evidence does
                not support a conclusion, say so and request the missing information.
                For response-time, latency, or performance questions, report explicit durations
                and units exactly as they appear in the evidence. Do not invent values or
                calculate averages or percentiles unless the evidence supports that calculation.
                If no response-time measurements are present, say that they were not found.
                Every factual claim and recommendation must cite one or more exact chunkId
                values from the supplied evidence. Never cite a value not supplied.
                Return only a single valid JSON object with exactly these properties:
                incidentSummary, incidentSummaryEvidenceIds, observedFacts,
                relevantLogEvents, errorPatterns, possibleRootCauses, recommendedActions,
                evidenceStrength, evidenceStrengthRationale, evidenceStrengthEvidenceIds.
                Each item in observedFacts, relevantLogEvents, errorPatterns,
                possibleRootCauses, and recommendedActions must have properties "claim"
                and "evidenceChunkIds". Use an empty array when there is no supported item.
                evidenceStrength must be one of INSUFFICIENT, LOW, MEDIUM, HIGH.
                Do not return engineerValidationStatus; it is set by the application.
                """;
    }

    public String userPrompt(String question, List<RetrievedLogEvidence> evidence) {
        try {
            return "Engineer question:\n" + question
                    + "\n\nRetrieved log evidence (JSON):\n"
                    + objectMapper.writeValueAsString(evidence);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Could not serialize retrieved evidence for analysis.", ex);
        }
    }
}
