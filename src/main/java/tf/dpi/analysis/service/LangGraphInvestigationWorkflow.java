package tf.dpi.analysis.service;

import static org.bsc.langgraph4j.action.AsyncEdgeAction.edge_async;
import static org.bsc.langgraph4j.action.AsyncNodeAction.node_async;

import java.util.List;
import java.util.Map;

import org.bsc.langgraph4j.CompiledGraph;
import org.bsc.langgraph4j.GraphStateException;
import org.bsc.langgraph4j.StateGraph;
import org.bsc.langgraph4j.action.NodeAction;
import org.bsc.langgraph4j.state.AgentState;
import org.bsc.langgraph4j.state.Channels;
import org.springframework.stereotype.Component;

import tf.dpi.analysis.dto.InvestigationReport;
import tf.dpi.analysis.dto.LogAnalysisRequest;
import tf.dpi.analysis.dto.RetrievedLogEvidence;
import tf.dpi.model.SearchRequest;
import tf.dpi.model.SearchResult;
import tf.dpi.retrieval.LogRetrievalService;

@Component
public class LangGraphInvestigationWorkflow {

    static final String RETRIEVE = "retrieve";
    static final String GENERATE = "generate";
    static final String INSUFFICIENT_EVIDENCE = "insufficient_evidence";

    private final CompiledGraph<InvestigationState> graph;

    public LangGraphInvestigationWorkflow(
            LogRetrievalService retrievalService,
            InvestigationReportGenerator reportGenerator) throws GraphStateException {
        StateGraph<InvestigationState> stateGraph =
                new StateGraph<>(InvestigationState.SCHEMA, InvestigationState::new)
                        .addNode(RETRIEVE, node_async(new RetrieveNode(retrievalService)))
                        .addNode(GENERATE, node_async(new GenerateNode(reportGenerator)))
                        .addNode(INSUFFICIENT_EVIDENCE,
                                node_async(new InsufficientEvidenceNode()))
                        .addEdge(StateGraph.START, RETRIEVE)
                        .addConditionalEdges(
                                RETRIEVE,
                                edge_async(state ->
                                        state.evidence().isEmpty()
                                                ? INSUFFICIENT_EVIDENCE
                                                : GENERATE),
                                Map.of(
                                        INSUFFICIENT_EVIDENCE, INSUFFICIENT_EVIDENCE,
                                        GENERATE, GENERATE))
                        .addEdge(GENERATE, StateGraph.END)
                        .addEdge(INSUFFICIENT_EVIDENCE, StateGraph.END);
        this.graph = stateGraph.compile();
    }

    public InvestigationState investigate(LogAnalysisRequest request, int topK) {
        InvestigationState state = graph.invoke(Map.of(
                        InvestigationState.REQUEST_KEY, request,
                        InvestigationState.TOP_K_KEY, topK))
                .orElseThrow(() -> new IllegalStateException(
                        "LangGraph4j returned no investigation state."));
        return state;
    }

    static final class InvestigationState extends AgentState {
        static final String REQUEST_KEY = "request";
        static final String TOP_K_KEY = "topK";
        static final String EVIDENCE_KEY = "evidence";
        static final String REPORT_KEY = "report";
        static final String STATUS_KEY = "status";

        static final Map<String, org.bsc.langgraph4j.state.Channel<?>> SCHEMA = Map.of(
                REQUEST_KEY, Channels.<LogAnalysisRequest>base(
                        () -> new LogAnalysisRequest("", null, null, null, null, null,
                                null, null, null)),
                TOP_K_KEY, Channels.<Integer>base(() -> 0),
                EVIDENCE_KEY, Channels.<List<RetrievedLogEvidence>>base(
                        () -> List.<RetrievedLogEvidence>of()),
                REPORT_KEY, Channels.<InvestigationReport>base(
                        LangGraphInvestigationWorkflow::insufficientEvidenceReport),
                STATUS_KEY, Channels.<String>base(() -> "PENDING"));

        InvestigationState(Map<String, Object> initData) {
            super(initData);
        }

        LogAnalysisRequest request() {
            return this.<LogAnalysisRequest>value(REQUEST_KEY).orElseThrow();
        }

        int topK() {
            return value(TOP_K_KEY, 0);
        }

        @SuppressWarnings("unchecked")
        List<RetrievedLogEvidence> evidence() {
            return value(EVIDENCE_KEY, List.of());
        }

        InvestigationReport report() {
            return this.<InvestigationReport>value(REPORT_KEY).orElseThrow();
        }

        String status() {
            return value(STATUS_KEY, "PENDING");
        }
    }

    private record RetrieveNode(LogRetrievalService retrievalService)
            implements NodeAction<InvestigationState> {
        @Override
        public Map<String, Object> apply(InvestigationState state) {
            LogAnalysisRequest request = state.request();
            SearchRequest searchRequest = new SearchRequest();
            searchRequest.setQueryText(request.question().trim());
            searchRequest.setServiceName(request.serviceName());
            searchRequest.setLogLevel(request.logLevel());
            searchRequest.setErrorType(request.errorType());
            searchRequest.setTraceId(request.traceId());
            searchRequest.setSourceIndex(request.sourceIndex());
            searchRequest.setStartTime(request.startTime());
            searchRequest.setEndTime(request.endTime());
            searchRequest.setTopK(state.topK());

            List<RetrievedLogEvidence> evidence = retrievalService.retrieve(searchRequest).stream()
                    .map(LangGraphInvestigationWorkflow::toEvidence)
                    .toList();
            return Map.of(
                    InvestigationState.EVIDENCE_KEY, evidence,
                    InvestigationState.STATUS_KEY,
                    evidence.isEmpty() ? "INSUFFICIENT_EVIDENCE" : "RETRIEVED");
        }
    }

    private record GenerateNode(InvestigationReportGenerator reportGenerator)
            implements NodeAction<InvestigationState> {
        @Override
        public Map<String, Object> apply(InvestigationState state) {
            InvestigationReport report = reportGenerator.generate(
                    state.request().question().trim(), state.evidence());
            return Map.of(
                    InvestigationState.REPORT_KEY, report,
                    InvestigationState.STATUS_KEY, "COMPLETED");
        }
    }

    private static final class InsufficientEvidenceNode
            implements NodeAction<InvestigationState> {
        @Override
        public Map<String, Object> apply(InvestigationState state) {
            return Map.of(
                    InvestigationState.REPORT_KEY, insufficientEvidenceReport(),
                    InvestigationState.STATUS_KEY, "INSUFFICIENT_EVIDENCE");
        }
    }

    private static RetrievedLogEvidence toEvidence(SearchResult result) {
        if (result.getSimilarityScore() == null) {
            throw new IllegalStateException(
                    "Vector search returned a result without a similarity score.");
        }
        return new RetrievedLogEvidence(
                result.getChunkId(),
                result.getServiceName(),
                result.getLogLevel(),
                result.getErrorType(),
                result.getChunkText(),
                result.getTimestampStart(),
                result.getTimestampEnd(),
                result.getTraceId(),
                result.getSourceIndex(),
                result.getSimilarityScore());
    }

    private static InvestigationReport insufficientEvidenceReport() {
        return new InvestigationReport(
                "There is insufficient retrieved log evidence to answer this question.",
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                InvestigationReport.EvidenceStrength.INSUFFICIENT,
                "No log chunks matched the question and supplied filters.",
                List.of(),
                "NOT_VALIDATED");
    }
}
