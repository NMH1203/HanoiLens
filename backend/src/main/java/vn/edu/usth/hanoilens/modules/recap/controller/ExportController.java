package vn.edu.usth.hanoilens.modules.recap.controller;

import java.util.UUID;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import vn.edu.usth.hanoilens.modules.media.MediaApi;
import vn.edu.usth.hanoilens.modules.media.MediaApi.ExportView;
import vn.edu.usth.hanoilens.shared.ApiException;
import vn.edu.usth.hanoilens.shared.ApiResponse;
import vn.edu.usth.hanoilens.shared.Ids;
import vn.edu.usth.hanoilens.shared.Principals;

/**
 * Shared {@code GET /v1/exports/{exportId}} endpoint (T40 photo exports via {@link MediaApi},
 * ready for T49 album exports in {@code recap} without creating a circular module dependency).
 */
@RestController
class ExportController {

    private final MediaApi mediaApi;

    ExportController(MediaApi mediaApi) {
        this.mediaApi = mediaApi;
    }

    @GetMapping("/v1/exports/{exportId}")
    ApiResponse<ExportView> getExport(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable String exportId) {
        UUID userId = Principals.userId(jwt);
        UUID id = Ids.parseOrNotFound(exportId);
        ExportView export = mediaApi.findPhotoExport(userId, id)
                .orElseThrow(() -> ApiException.notFound("Export not found."));
        return ApiResponse.of(export);
    }
}
