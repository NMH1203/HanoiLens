package vn.edu.usth.hanoilens.modules.destination.controller;

import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vn.edu.usth.hanoilens.modules.destination.dto.QaDtos.QaAnswerView;
import vn.edu.usth.hanoilens.modules.destination.dto.QaDtos.QaRequest;
import vn.edu.usth.hanoilens.modules.destination.service.HistoricalQaService;
import vn.edu.usth.hanoilens.shared.AiRateLimiter;
import vn.edu.usth.hanoilens.shared.ApiResponse;
import vn.edu.usth.hanoilens.shared.Principals;

/**
 * Transport endpoint for Model 2 Historical RAG Q&A ({@code POST /v1/ai/qa}, T36).
 */
@RestController
@RequestMapping("/v1/ai")
class HistoricalQaController {

    private final HistoricalQaService qaService;
    private final AiRateLimiter rateLimiter;

    HistoricalQaController(HistoricalQaService qaService, AiRateLimiter rateLimiter) {
        this.qaService = qaService;
        this.rateLimiter = rateLimiter;
    }

    @PostMapping("/qa")
    ApiResponse<QaAnswerView> askHistoricalQuestion(
            @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody QaRequest request,
            HttpServletResponse response) {
        UUID userId = Principals.userId(jwt);
        AiRateLimiter.Quota quota = rateLimiter.checkOrThrow(userId);
        response.setHeader(AiRateLimiter.HEADER_LIMIT, String.valueOf(quota.limit()));
        response.setHeader(AiRateLimiter.HEADER_REMAINING, String.valueOf(quota.remaining()));
        response.setHeader(AiRateLimiter.HEADER_RESET, String.valueOf(quota.resetSeconds()));
        QaAnswerView answer = qaService.ask(userId, request);
        return ApiResponse.of(answer);
    }
}
