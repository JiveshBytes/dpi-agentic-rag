package tf.dpi.analysis.controller;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import tf.dpi.analysis.dto.LogAnalysisRequest;
import tf.dpi.analysis.dto.LogAnalysisResponse;
import tf.dpi.analysis.service.LogRagService;

@RestController
@RequestMapping("/api/v1/log-analysis")
public class LogAnalysisController {

    private final LogRagService ragService;

    public LogAnalysisController(LogRagService ragService) {
        this.ragService = ragService;
    }

    @PostMapping("/investigate")
    public LogAnalysisResponse investigate(@RequestBody LogAnalysisRequest request) {
        try {
            return ragService.investigate(request);
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, ex.getMessage(), ex);
        }
    }
}
