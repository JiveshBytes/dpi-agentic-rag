package tf.dpi.analysis.controller;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.mockito.ArgumentCaptor;

import tf.dpi.analysis.dto.InvestigationReport;
import tf.dpi.analysis.dto.LogAnalysisRequest;
import tf.dpi.analysis.dto.LogAnalysisResponse;
import tf.dpi.analysis.service.LogRagService;

class LogAnalysisControllerTest {

    @Test
    void acceptsQuestionWithoutOptionalFilters() throws Exception {
        LogRagService ragService = mock(LogRagService.class);
        LogAnalysisResponse response = new LogAnalysisResponse(
                UUID.randomUUID(), "Why is auth-api failing?", "INSUFFICIENT_EVIDENCE",
                new InvestigationReport("Insufficient evidence.", List.of(), List.of(), List.of(),
                        List.of(), List.of(), List.of(), List.of(),
                        InvestigationReport.EvidenceStrength.INSUFFICIENT, "No matching chunks.", List.of(),
                        "NOT_VALIDATED"),
                List.of(), List.of());
        when(ragService.investigate(any(LogAnalysisRequest.class))).thenReturn(response);
        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new LogAnalysisController(ragService)).build();
        ObjectMapper objectMapper = new ObjectMapper();

        mockMvc.perform(post("/api/v1/log-analysis/investigate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(
                                new LogAnalysisRequest("Why is auth-api failing?", null, null, null,
                                        null, null, null, null, null))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.question").value("Why is auth-api failing?"))
                .andExpect(jsonPath("$.status").value("INSUFFICIENT_EVIDENCE"))
                .andExpect(jsonPath("$.evidence").isArray());

        ArgumentCaptor<LogAnalysisRequest> request = ArgumentCaptor.forClass(LogAnalysisRequest.class);
        verify(ragService).investigate(request.capture());
        org.junit.jupiter.api.Assertions.assertEquals(null, request.getValue().serviceName());
        org.junit.jupiter.api.Assertions.assertEquals(null, request.getValue().startTime());
    }
}
