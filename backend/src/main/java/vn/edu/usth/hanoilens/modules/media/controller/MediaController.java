package vn.edu.usth.hanoilens.modules.media.controller;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vn.edu.usth.hanoilens.modules.media.dto.MediaDtos.CompleteUploadRequest;
import vn.edu.usth.hanoilens.modules.media.dto.MediaDtos.CreateUploadRequest;
import vn.edu.usth.hanoilens.modules.media.service.MediaService;
import vn.edu.usth.hanoilens.shared.ApiResponse;
import vn.edu.usth.hanoilens.shared.IdempotencyService;
import vn.edu.usth.hanoilens.shared.IdempotencyService.Result;
import vn.edu.usth.hanoilens.shared.Ids;
import vn.edu.usth.hanoilens.shared.Principals;

@RestController
@RequestMapping("/v1/media")
class MediaController {

    private static final String IDEMPOTENCY_KEY = "Idempotency-Key";

    private final MediaService mediaService;
    private final IdempotencyService idempotency;

    MediaController(MediaService mediaService, IdempotencyService idempotency) {
        this.mediaService = mediaService;
        this.idempotency = idempotency;
    }

    @PostMapping("/uploads")
    ResponseEntity<JsonNode> createUpload(
            @AuthenticationPrincipal Jwt jwt,
            @RequestHeader(value = IDEMPOTENCY_KEY, required = false) String key,
            @Valid @RequestBody CreateUploadRequest body,
            HttpServletRequest http) {
        UUID userId = Principals.userId(jwt);
        return run(userId, key, http, body,
                () -> new Result(201, ApiResponse.of(mediaService.createUpload(userId, body))));
    }

    @PostMapping("/uploads/{uploadId}/complete")
    ResponseEntity<JsonNode> completeUpload(
            @AuthenticationPrincipal Jwt jwt,
            @RequestHeader(value = IDEMPOTENCY_KEY, required = false) String key,
            @PathVariable String uploadId,
            @RequestBody(required = false) CompleteUploadRequest body,
            HttpServletRequest http) {
        UUID userId = Principals.userId(jwt);
        UUID id = Ids.parseOrNotFound(uploadId);
        CompleteUploadRequest payload = body != null ? body : new CompleteUploadRequest(null);
        return run(userId, key, http, payload,
                () -> new Result(202, ApiResponse.of(mediaService.completeUpload(userId, id, payload))));
    }

    private ResponseEntity<JsonNode> run(UUID userId, String key, HttpServletRequest http, Object body,
            java.util.function.Supplier<Result> action) {
        IdempotencyService.StoredResponse stored = idempotency.execute(userId, key, http.getMethod(),
                http.getRequestURI(), body, action);
        return ResponseEntity.status(stored.status()).body(stored.body());
    }
}
