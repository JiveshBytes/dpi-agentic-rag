package tf.dpi.analysis.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import tf.dpi.analysis.dto.InvestigationReport;
import tf.dpi.analysis.dto.LogAnalysisRequest;
import tf.dpi.analysis.dto.LogAnalysisResponse;
import tf.dpi.model.SearchResult;
import tf.dpi.retrieval.LogRetrievalService;

class LogRagServiceTest {

    @Test
    void returnsGroundedReportAndPreservesEvidenceReferences() {
        LogRetrievalService retrieval = mock(LogRetrievalService.class);
        InvestigationReportGenerator generator = mock(InvestigationReportGenerator.class);
        ConversationalResponseGenerator conversational = mock(ConversationalResponseGenerator.class);
        UUID chunkId = UUID.randomUUID();
        Instant timestamp = Instant.parse("2026-12-01T10:10:00Z");
        SearchResult result = new SearchResult(
                chunkId, "auth-api", "ERROR", "ConnectionException", "connection refused",
                timestamp, timestamp, "trace-1", "logstash-2026.12.01", 0.92);
        when(retrieval.retrieve(org.mockito.ArgumentMatchers.any())).thenReturn(List.of(result));
        InvestigationReport report = new InvestigationReport(
                "Database connections were refused.", List.of(chunkId), List.of(), List.of("auth-api"),
                List.of(), List.of(), List.of(), List.of(),
                InvestigationReport.EvidenceStrength.MEDIUM, "One matching error.", List.of(chunkId),
                "NOT_VALIDATED");
        when(generator.generate(org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyList())).thenReturn(report);
        LogRagService service = new LogRagService(retrieval, generator, conversational, 5, 20);

        LogAnalysisResponse response = service.investigate(
                new LogAnalysisRequest("Why is auth-api failing?", null, null, null, null, null,
                        null, null, null));

        assertEquals("COMPLETED", response.status());
        assertEquals(chunkId, response.evidence().get(0).chunkId());
        assertEquals("logstash-2026.12.01", response.evidenceReferences().get(0).sourceIndex());
        assertEquals(List.of(chunkId), response.report().incidentSummaryEvidenceIds());
        assertEquals("NOT_VALIDATED", response.report().engineerValidationStatus());
    }

    @Test
    void reportsInsufficientEvidenceWithoutCallingTheLanguageModel() {
        LogRetrievalService retrieval = mock(LogRetrievalService.class);
        InvestigationReportGenerator generator = mock(InvestigationReportGenerator.class);
        ConversationalResponseGenerator conversational = mock(ConversationalResponseGenerator.class);
        when(retrieval.retrieve(org.mockito.ArgumentMatchers.any())).thenReturn(List.of());
        LogRagService service = new LogRagService(retrieval, generator, conversational, 5, 20);

        LogAnalysisResponse response = service.investigate(
                new LogAnalysisRequest("Why is auth-api failing?", null, null, null, null, null,
                        null, null, null));

        assertEquals("INSUFFICIENT_EVIDENCE", response.status());
        assertEquals(InvestigationReport.EvidenceStrength.INSUFFICIENT, response.report().evidenceStrength());
        assertFalse(response.report().incidentSummary().isBlank());
        verify(generator, never()).generate(org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyList());
    }

    @Test
    void greetingsUseConversationalModelWithoutRetrievingLogs() {
        LogRetrievalService retrieval = mock(LogRetrievalService.class);
        InvestigationReportGenerator generator = mock(InvestigationReportGenerator.class);
        ConversationalResponseGenerator conversational = mock(ConversationalResponseGenerator.class);
        when(conversational.generate("Hi")).thenReturn("Hi! How can I help?");
        LogRagService service = new LogRagService(retrieval, generator, conversational, 5, 20);

        LogAnalysisResponse response = service.investigate(
                new LogAnalysisRequest("Hi", null, null, null, null, null,
                        null, null, null));

        assertEquals("CONVERSATIONAL", response.status());
        assertEquals("Hi! How can I help?", response.report().incidentSummary());
        assertEquals(List.of(), response.evidence());
        verify(retrieval, never()).retrieve(org.mockito.ArgumentMatchers.any());
        verify(generator, never()).generate(org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyList());
        verify(conversational).generate("Hi");
    }

    @Test
    void ambiguousErrorQuestionRequestsClarificationWithoutRetrieval() {
        LogRetrievalService retrieval = mock(LogRetrievalService.class);
        InvestigationReportGenerator generator = mock(InvestigationReportGenerator.class);
        ConversationalResponseGenerator conversational = mock(ConversationalResponseGenerator.class);
        when(conversational.generate("Did you find any error?")).thenReturn(
                "I can check the indexed logs. Which service should I look at?");
        LogRagService service = new LogRagService(retrieval, generator, conversational, 5, 20);

        LogAnalysisResponse response = service.investigate(
                new LogAnalysisRequest("Did you find any error?", null, null, null, null, null,
                        null, null, null));

        assertEquals("CONVERSATIONAL", response.status());
        assertFalse(response.report().incidentSummary().isBlank());
        verify(retrieval, never()).retrieve(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void systemKnowledgeQuestionExplainsDataSourcesWithoutRetrieval() {
        LogRetrievalService retrieval = mock(LogRetrievalService.class);
        InvestigationReportGenerator generator = mock(InvestigationReportGenerator.class);
        ConversationalResponseGenerator conversational = mock(ConversationalResponseGenerator.class);
        when(conversational.generate("What is PostgreSQL used for?")).thenReturn(
                "PostgreSQL with pgvector stores masked log chunks and embeddings.");
        LogRagService service = new LogRagService(retrieval, generator, conversational, 5, 20);

        LogAnalysisResponse response = service.investigate(
                new LogAnalysisRequest("What is PostgreSQL used for?", null, null, null, null, null,
                        null, null, null));

        assertEquals("CONVERSATIONAL", response.status());
        assertEquals("PostgreSQL with pgvector stores masked log chunks and embeddings.",
                response.report().incidentSummary());
        assertEquals(List.of(), response.evidence());
        verify(retrieval, never()).retrieve(org.mockito.ArgumentMatchers.any());
        verify(generator, never()).generate(org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyList());
    }

    @Test
    void investigationQuestionStillUsesRetrieval() {
        LogRetrievalService retrieval = mock(LogRetrievalService.class);
        InvestigationReportGenerator generator = mock(InvestigationReportGenerator.class);
        ConversationalResponseGenerator conversational = mock(ConversationalResponseGenerator.class);
        when(retrieval.retrieve(org.mockito.ArgumentMatchers.any())).thenReturn(List.of());
        LogRagService service = new LogRagService(retrieval, generator, conversational, 5, 20);

        LogAnalysisResponse response = service.investigate(
                new LogAnalysisRequest("Why is auth-api failing?", null, null, null, null, null,
                        null, null, null));

        assertEquals("INSUFFICIENT_EVIDENCE", response.status());
        verify(retrieval).retrieve(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void databaseIssueQuestionSearchesIndexedLogs() {
        LogRetrievalService retrieval = mock(LogRetrievalService.class);
        InvestigationReportGenerator generator = mock(InvestigationReportGenerator.class);
        ConversationalResponseGenerator conversational = mock(ConversationalResponseGenerator.class);
        when(retrieval.retrieve(org.mockito.ArgumentMatchers.any())).thenReturn(List.of());
        LogRagService service = new LogRagService(retrieval, generator, conversational, 5, 20);

        LogAnalysisResponse response = service.investigate(
                new LogAnalysisRequest("Is there any issue with the DB?", null, null, null, null, null,
                        null, null, null));

        assertEquals("INSUFFICIENT_EVIDENCE", response.status());
        verify(retrieval).retrieve(org.mockito.ArgumentMatchers.any());
        verify(conversational, never()).generate(org.mockito.ArgumentMatchers.anyString());
    }

    @Test
    void responseTimeQuestionSearchesIndexedLogs() {
        LogRetrievalService retrieval = mock(LogRetrievalService.class);
        InvestigationReportGenerator generator = mock(InvestigationReportGenerator.class);
        ConversationalResponseGenerator conversational = mock(ConversationalResponseGenerator.class);
        when(retrieval.retrieve(org.mockito.ArgumentMatchers.any())).thenReturn(List.of());
        LogRagService service = new LogRagService(retrieval, generator, conversational, 5, 20);

        LogAnalysisResponse response = service.investigate(
                new LogAnalysisRequest("What is the response time for auth-api?", null, null, null,
                        null, null, null, null, null));

        assertEquals("INSUFFICIENT_EVIDENCE", response.status());
        verify(retrieval).retrieve(org.mockito.ArgumentMatchers.any());
        verify(conversational, never()).generate(org.mockito.ArgumentMatchers.anyString());
    }
}
