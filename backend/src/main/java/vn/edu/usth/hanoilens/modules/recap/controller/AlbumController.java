package vn.edu.usth.hanoilens.modules.recap.controller;

import com.fasterxml.jackson.databind.JsonNode;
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
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import vn.edu.usth.hanoilens.modules.media.MediaApi.ExportView;
import vn.edu.usth.hanoilens.modules.recap.dto.RecapDtos.AlbumCreatedView;
import vn.edu.usth.hanoilens.modules.recap.dto.RecapDtos.AlbumExportRequest;
import vn.edu.usth.hanoilens.modules.recap.dto.RecapDtos.AlbumView;
import vn.edu.usth.hanoilens.modules.recap.dto.RecapDtos.CreateAlbumRequest;
import vn.edu.usth.hanoilens.modules.recap.dto.RecapDtos.UpdateAlbumRequest;
import vn.edu.usth.hanoilens.modules.recap.service.AlbumExportService;
import vn.edu.usth.hanoilens.modules.recap.service.AlbumService;
import vn.edu.usth.hanoilens.modules.recap.service.AlbumService.UpdateAlbumOutcome;
import vn.edu.usth.hanoilens.shared.ApiResponse;
import vn.edu.usth.hanoilens.shared.IdempotencyService;
import vn.edu.usth.hanoilens.shared.Ids;
import vn.edu.usth.hanoilens.shared.PagedResponse;
import vn.edu.usth.hanoilens.shared.Principals;

/**
 * Authenticated private endpoints for {@code JOURNEY} and {@code DESTINATION} albums and album
 * ZIP/PDF exports (docs/API.md §9, Task T49).
 */
@RestController
@RequestMapping("/v1/albums")
public class AlbumController {

    private final AlbumService albumService;
    private final AlbumExportService albumExportService;
    private final IdempotencyService idempotency;

    public AlbumController(
            AlbumService albumService,
            AlbumExportService albumExportService,
            IdempotencyService idempotency) {
        this.albumService = albumService;
        this.albumExportService = albumExportService;
        this.idempotency = idempotency;
    }

    @GetMapping
    public PagedResponse<AlbumView> listAlbums(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) String destinationId,
            @RequestParam(required = false) String kind,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String cursor,
            @RequestParam(required = false) Integer limit) {
        UUID userId = Principals.userId(jwt);
        return albumService.listAlbums(userId, destinationId, kind, status, cursor, limit);
    }

    @PostMapping
    public ResponseEntity<JsonNode> createAlbum(
            @AuthenticationPrincipal Jwt jwt,
            @RequestHeader(value = IdempotencyService.HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody CreateAlbumRequest body) {
        UUID userId = Principals.userId(jwt);
        return idempotency.execute(
                userId,
                idempotencyKey,
                "POST",
                "/v1/albums",
                body,
                () -> {
                    AlbumCreatedView created = albumService.createAlbum(userId, body);
                    return new IdempotencyService.Result(202, ApiResponse.of(created));
                }
        ).toResponseEntity();
    }

    @GetMapping("/{albumId}")
    public ApiResponse<AlbumView> getAlbum(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable String albumId) {
        UUID userId = Principals.userId(jwt);
        return ApiResponse.of(albumService.getAlbum(userId, Ids.parseOrNotFound(albumId)));
    }

    @PatchMapping("/{albumId}")
    public ResponseEntity<?> updateAlbum(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable String albumId,
            @Valid @RequestBody UpdateAlbumRequest body) {
        UUID userId = Principals.userId(jwt);
        UpdateAlbumOutcome outcome = albumService.updateAlbum(userId, Ids.parseOrNotFound(albumId), body);
        if (outcome.recomposing()) {
            return ResponseEntity.status(HttpStatus.ACCEPTED).body(ApiResponse.of(outcome.createdView()));
        }
        return ResponseEntity.ok(ApiResponse.of(outcome.albumView()));
    }

    @DeleteMapping("/{albumId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteAlbum(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable String albumId) {
        UUID userId = Principals.userId(jwt);
        albumService.deleteAlbum(userId, Ids.parseOrNotFound(albumId));
    }

    @PostMapping("/{albumId}/exports")
    public ResponseEntity<JsonNode> createAlbumExport(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable String albumId,
            @RequestHeader(value = IdempotencyService.HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody AlbumExportRequest body) {
        UUID userId = Principals.userId(jwt);
        UUID id = Ids.parseOrNotFound(albumId);
        return idempotency.execute(
                userId,
                idempotencyKey,
                "POST",
                "/v1/albums/" + id + "/exports",
                body,
                () -> {
                    ExportView created = albumExportService.createAlbumExport(userId, id, body);
                    return new IdempotencyService.Result(202, ApiResponse.of(created));
                }
        ).toResponseEntity();
    }
}
