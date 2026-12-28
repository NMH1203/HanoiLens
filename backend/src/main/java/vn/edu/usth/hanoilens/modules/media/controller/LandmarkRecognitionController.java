package vn.edu.usth.hanoilens.modules.media.controller;

import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vn.edu.usth.hanoilens.modules.media.dto.RecognitionDtos.RecognitionUnlockView;
import vn.edu.usth.hanoilens.modules.media.dto.RecognitionDtos.RecognitionView;
import vn.edu.usth.hanoilens.modules.media.dto.RecognitionDtos.RecognizeAndUnlockHeritageRequest;
import vn.edu.usth.hanoilens.modules.media.dto.RecognitionDtos.RecognizeLandmarkRequest;
import vn.edu.usth.hanoilens.modules.media.service.LandmarkRecognitionService;
import vn.edu.usth.hanoilens.shared.AiRateLimiter;
import vn.edu.usth.hanoilens.shared.ApiResponse;
import vn.edu.usth.hanoilens.shared.Principals;

/**
 * Transport endpoint for Model 1 landmark recognition ({@code POST /v1/ai/recognize-landmark}, T36).
 */
@RestController
@RequestMapping("/v1/ai")
class LandmarkRecognitionController {

    private final LandmarkRecognitionService recognitionService;
    private final AiRateLimiter rateLimiter;

    LandmarkRecognitionController(LandmarkRecognitionService recognitionService, AiRateLimiter rateLimiter) {
        this.recognitionService = recognitionService;
        this.rateLimiter = rateLimiter;
    }

    @PostMapping("/recognize-landmark")
    ApiResponse<RecognitionView> recognizeLandmark(
            @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody RecognizeLandmarkRequest request,
            HttpServletResponse response) {
        UUID userId = Principals.userId(jwt);
        AiRateLimiter.Quota quota = rateLimiter.checkOrThrow(userId);
        response.setHeader(AiRateLimiter.HEADER_LIMIT, String.valueOf(quota.limit()));
        response.setHeader(AiRateLimiter.HEADER_REMAINING, String.valueOf(quota.remaining()));
        response.setHeader(AiRateLimiter.HEADER_RESET, String.valueOf(quota.resetSeconds()));
        RecognitionView result = recognitionService.recognize(userId, request.photoId());
        return ApiResponse.of(result);
    }

    @PostMapping("/recognize-and-unlock-heritage")
    ApiResponse<RecognitionUnlockView> recognizeAndUnlockHeritage(
            @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody RecognizeAndUnlockHeritageRequest request,
            HttpServletResponse response) {
        UUID userId = Principals.userId(jwt);
        AiRateLimiter.Quota quota = rateLimiter.checkOrThrow(userId);
        response.setHeader(AiRateLimiter.HEADER_LIMIT, String.valueOf(quota.limit()));
        response.setHeader(AiRateLimiter.HEADER_REMAINING, String.valueOf(quota.remaining()));
        response.setHeader(AiRateLimiter.HEADER_RESET, String.valueOf(quota.resetSeconds()));
        RecognitionUnlockView result = recognitionService.recognizeAndUnlockHeritage(userId, request);
        return ApiResponse.of(result);
    }
}
