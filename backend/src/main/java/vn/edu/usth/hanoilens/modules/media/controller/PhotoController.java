package vn.edu.usth.hanoilens.modules.media.controller;

import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import vn.edu.usth.hanoilens.modules.media.dto.MediaDtos.PhotoResponse;
import vn.edu.usth.hanoilens.modules.media.dto.MediaDtos.UpdatePhotoRequest;
import vn.edu.usth.hanoilens.modules.media.service.MediaService;
import vn.edu.usth.hanoilens.shared.ApiResponse;
import vn.edu.usth.hanoilens.shared.Ids;
import vn.edu.usth.hanoilens.shared.PagedResponse;
import vn.edu.usth.hanoilens.shared.Principals;

@RestController
class PhotoController {

    private final MediaService mediaService;

    PhotoController(MediaService mediaService) {
        this.mediaService = mediaService;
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
}
