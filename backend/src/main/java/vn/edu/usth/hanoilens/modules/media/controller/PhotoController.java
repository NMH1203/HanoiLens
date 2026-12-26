package vn.edu.usth.hanoilens.modules.media.controller;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import vn.edu.usth.hanoilens.modules.media.dto.MediaDtos.PhotoEditRequest;
import vn.edu.usth.hanoilens.modules.media.dto.MediaDtos.PhotoExportRequest;
import vn.edu.usth.hanoilens.modules.media.dto.MediaDtos.PhotoResponse;
import vn.edu.usth.hanoilens.modules.media.dto.MediaDtos.UpdatePhotoRequest;
import vn.edu.usth.hanoilens.modules.media.service.MediaService;
import vn.edu.usth.hanoilens.modules.media.service.PhotoEditService;
import vn.edu.usth.hanoilens.modules.media.service.PhotoExportService;
import vn.edu.usth.hanoilens.shared.ApiResponse;
import vn.edu.usth.hanoilens.shared.IdempotencyService;
import vn.edu.usth.hanoilens.shared.IdempotencyService.Result;
import vn.edu.usth.hanoilens.shared.Ids;
import vn.edu.usth.hanoilens.shared.PagedResponse;
import vn.edu.usth.hanoilens.shared.Principals;

@RestController
class PhotoController {

    private static final String IDEMPOTENCY_KEY = "Idempotency-Key";

    private final MediaService mediaService;
    private final PhotoEditService photoEditService;
    private final PhotoExportService photoExportService;
    private final IdempotencyService idempotency;

    PhotoController(
            MediaService mediaService,
            PhotoEditService photoEditService,
            PhotoExportService photoExportService,
            IdempotencyService idempotency) {
        this.mediaService = mediaService;
        this.photoEditService = photoEditService;
        this.photoExportService = photoExportService;
        this.idempotency = idempotency;
    }

    @GetMapping("/v1/photos/{photoId}")
    ApiResponse<PhotoResponse> getPhoto(@AuthenticationPrincipal Jwt jwt, @PathVariable String photoId) {
        UUID userId = Principals.userId(jwt);
        UUID id = Ids.parseOrNotFound(photoId);
        return ApiResponse.of(mediaService.getPhoto(userId, id));
    }

    @GetMapping("/v1/visits/{visitId}/photos")
    PagedResponse<PhotoResponse> listVisitPhotos(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable String visitId,
            @RequestParam(required = false) String cursor,
            @RequestParam(required = false) Integer limit) {
        UUID userId = Principals.userId(jwt);
        UUID id = Ids.parseOrNotFound(visitId);
        return mediaService.listVisitPhotos(userId, id, cursor, limit);
    }

    @PatchMapping("/v1/photos/{photoId}")
    ApiResponse<PhotoResponse> updatePhoto(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable String photoId,
            @Valid @RequestBody UpdatePhotoRequest body) {
        UUID userId = Principals.userId(jwt);
        UUID id = Ids.parseOrNotFound(photoId);
        return ApiResponse.of(mediaService.updatePhoto(userId, id, body));
    }

    @DeleteMapping("/v1/photos/{photoId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deletePhoto(@AuthenticationPrincipal Jwt jwt, @PathVariable String photoId) {
        UUID userId = Principals.userId(jwt);
        UUID id = Ids.parseOrNotFound(photoId);
        mediaService.deletePhoto(userId, id);
    }

    @PostMapping("/v1/photos/{photoId}/edits")
    ResponseEntity<JsonNode> createPhotoEdit(
            @AuthenticationPrincipal Jwt jwt,
            @RequestHeader(value = IDEMPOTENCY_KEY, required = false) String key,
            @PathVariable String photoId,
            @Valid @RequestBody PhotoEditRequest body,
            HttpServletRequest http) {
        UUID userId = Principals.userId(jwt);
        UUID id = Ids.parseOrNotFound(photoId);
        IdempotencyService.StoredResponse stored = idempotency.execute(
                userId,
                key,
                http.getMethod(),
                http.getRequestURI(),
                body,
                () -> new Result(202, ApiResponse.of(photoEditService.createPhotoEdit(userId, id, body))));
        return ResponseEntity.status(stored.status()).body(stored.body());
    }

    @PostMapping("/v1/photos/{photoId}/exports")
    ResponseEntity<JsonNode> createPhotoExport(
            @AuthenticationPrincipal Jwt jwt,
            @RequestHeader(value = IDEMPOTENCY_KEY, required = false) String key,
            @PathVariable String photoId,
            @Valid @RequestBody PhotoExportRequest body,
            HttpServletRequest http) {
        UUID userId = Principals.userId(jwt);
        UUID id = Ids.parseOrNotFound(photoId);
        IdempotencyService.StoredResponse stored = idempotency.execute(
                userId,
                key,
                http.getMethod(),
                http.getRequestURI(),
                body,
                () -> new Result(202, ApiResponse.of(photoExportService.createPhotoExport(userId, id, body))));
        return ResponseEntity.status(stored.status()).body(stored.body());
    }
}
