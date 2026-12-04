package tf.dpi.analysis.service;

import java.util.List;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import tf.dpi.analysis.dto.EvidenceReference;
import tf.dpi.analysis.dto.InvestigationReport;
import tf.dpi.analysis.dto.LogAnalysisRequest;
import tf.dpi.analysis.dto.LogAnalysisResponse;
import tf.dpi.analysis.dto.RetrievedLogEvidence;
import tf.dpi.retrieval.LogRetrievalService;

@Service
public class LogRagService {

    private final LangGraphInvestigationWorkflow workflow;
    private final ConversationalResponseGenerator conversationalResponseGenerator;
    private final int defaultTopK;
    private final int maxTopK;

    public LogRagService(
            LogRetrievalService retrievalService,
            InvestigationReportGenerator reportGenerator,
            ConversationalResponseGenerator conversationalResponseGenerator,
            @Value("${mosip.rag.default-top-k:5}") int defaultTopK,
            @Value("${mosip.rag.max-top-k:20}") int maxTopK) {
        this(retrievalService, reportGenerator, conversationalResponseGenerator,
                newLangGraphWorkflow(retrievalService, reportGenerator),
                defaultTopK, maxTopK);
    }

    @Autowired
    public LogRagService(
            LogRetrievalService retrievalService,
            InvestigationReportGenerator reportGenerator,
            ConversationalResponseGenerator conversationalResponseGenerator,
            LangGraphInvestigationWorkflow workflow,
            @Value("${mosip.rag.default-top-k:5}") int defaultTopK,
            @Value("${mosip.rag.max-top-k:20}") int maxTopK) {
        if (defaultTopK < 1 || maxTopK < defaultTopK) {
            throw new IllegalArgumentException("RAG topK configuration must be positive and internally consistent.");
        }
        this.workflow = workflow;
        this.conversationalResponseGenerator = conversationalResponseGenerator;
        this.defaultTopK = defaultTopK;
        this.maxTopK = maxTopK;
    }

    private static LangGraphInvestigationWorkflow newLangGraphWorkflow(
            LogRetrievalService retrievalService,
            InvestigationReportGenerator reportGenerator) {
        try {
            return new LangGraphInvestigationWorkflow(retrievalService, reportGenerator);
        } catch (org.bsc.langgraph4j.GraphStateException ex) {
            throw new IllegalStateException("Failed to compile the LangGraph4j investigation workflow.", ex);
        }
    }

    public LogAnalysisResponse investigate(LogAnalysisRequest request) {
        validateRequest(request);

        if (LogInvestigationIntentRouter.isConversational(request)) {
            return conversationalResponse(request.question().trim());
        }

        int topK = request.topK() == null ? defaultTopK : request.topK();
        if (topK < 1 || topK > maxTopK) {
            throw new IllegalArgumentException("topK must be between 1 and " + maxTopK + ".");
        }

        LangGraphInvestigationWorkflow.InvestigationState state =
                workflow.investigate(request, topK);
        List<RetrievedLogEvidence> evidence = state.evidence();
        InvestigationReport report = state.report();
        return response(request.question().trim(), state.status(), report, evidence);
    }

    private LogAnalysisResponse response(
            String question, String status, InvestigationReport report, List<RetrievedLogEvidence> evidence) {
        List<EvidenceReference> references = evidence.stream()
                .map(item -> new EvidenceReference(
                        item.chunkId(), item.sourceIndex(), item.timestampStart(), item.timestampEnd()))
                .toList();
        return new LogAnalysisResponse(UUID.randomUUID(), question, status, report, evidence, references);
    }

    private LogAnalysisResponse conversationalResponse(String question) {
        String answer = conversationalResponseGenerator.generate(question);
        InvestigationReport report = new InvestigationReport(
                answer,
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                InvestigationReport.EvidenceStrength.INSUFFICIENT,
                "No log investigation was requested.",
                List.of(),
                "NOT_REQUIRED");
        return response(question, "CONVERSATIONAL", report, List.of());
    }

    private static void validateRequest(LogAnalysisRequest request) {
        if (request == null || request.question() == null || request.question().isBlank()) {
            throw new IllegalArgumentException("A non-empty question is required.");
        }
        if (request.startTime() != null && request.endTime() != null
                && request.startTime().isAfter(request.endTime())) {
            throw new IllegalArgumentException("startTime must be on or before endTime.");
        }
    }
}
