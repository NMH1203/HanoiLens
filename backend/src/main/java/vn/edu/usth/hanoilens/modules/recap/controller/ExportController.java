package vn.edu.usth.hanoilens.modules.recap.controller;

import java.util.UUID;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import vn.edu.usth.hanoilens.modules.media.MediaApi;
import vn.edu.usth.hanoilens.modules.media.MediaApi.ExportView;
import vn.edu.usth.hanoilens.modules.recap.service.AlbumExportService;
import vn.edu.usth.hanoilens.shared.ApiException;
import vn.edu.usth.hanoilens.shared.ApiResponse;
import vn.edu.usth.hanoilens.shared.Ids;
import vn.edu.usth.hanoilens.shared.Principals;

/**
 * Shared {@code GET /v1/exports/{exportId}} endpoint resolving both T49 album exports (owned by
 * {@code recap}) and T40 photo exports (via {@link MediaApi}) without creating a circular module
 * dependency.
 */
@RestController
class ExportController {

    private final AlbumExportService albumExportService;
    private final MediaApi mediaApi;

    ExportController(AlbumExportService albumExportService, MediaApi mediaApi) {
        this.albumExportService = albumExportService;
        this.mediaApi = mediaApi;
    }

    @GetMapping("/v1/exports/{exportId}")
    ApiResponse<ExportView> getExport(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable String exportId) {
        UUID userId = Principals.userId(jwt);
        UUID id = Ids.parseOrNotFound(exportId);
        ExportView export = albumExportService.findAlbumExport(userId, id)
                .or(() -> mediaApi.findPhotoExport(userId, id))
                .orElseThrow(() -> ApiException.notFound("Export not found."));
        return ApiResponse.of(export);
    }
}
