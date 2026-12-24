package vn.edu.usth.hanoilens.modules.media.controller;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;
import vn.edu.usth.hanoilens.modules.media.dto.MediaDtos.EditPresetsResponse;
import vn.edu.usth.hanoilens.modules.media.dto.MediaDtos.StickerEntryDto;
import vn.edu.usth.hanoilens.modules.media.service.EditCatalogueService;
import vn.edu.usth.hanoilens.shared.ApiResponse;
import vn.edu.usth.hanoilens.shared.Principals;

/**
 * Photo editor catalogue endpoints: {@code GET /v1/stickers} and {@code GET /v1/edit-presets}
 * (API.md §8, Task T48).
 */
@RestController
class EditCatalogueController {

    private final EditCatalogueService catalogueService;

    EditCatalogueController(EditCatalogueService catalogueService) {
        this.catalogueService = catalogueService;
    }

    @GetMapping("/v1/stickers")
    ResponseEntity<ApiResponse<List<StickerEntryDto>>> listStickers(@AuthenticationPrincipal Jwt jwt) {
        UUID userId = Principals.userId(jwt);
        List<StickerEntryDto> stickers = catalogueService.listStickers(userId, currentMediaBaseUrl());
        return ResponseEntity.ok()
                .cacheControl(CacheControl.maxAge(Duration.ofSeconds(60)).cachePrivate())
                .body(ApiResponse.of(stickers));
    }

    @GetMapping("/v1/edit-presets")
    ResponseEntity<ApiResponse<EditPresetsResponse>> listEditPresets() {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.maxAge(Duration.ofHours(1)).cachePrivate())
                .body(ApiResponse.of(catalogueService.listEditPresets(currentMediaBaseUrl())));
    }

    private static String currentMediaBaseUrl() {
        return ServletUriComponentsBuilder.fromCurrentContextPath()
                .path("/media")
                .build()
                .toUriString();
    }
}
