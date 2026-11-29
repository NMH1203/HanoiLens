package vn.edu.usth.hanoilens.modules.media.controller;

import java.util.UUID;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vn.edu.usth.hanoilens.modules.media.dto.MediaDtos.PhotoResponse;
import vn.edu.usth.hanoilens.modules.media.service.MediaService;
import vn.edu.usth.hanoilens.shared.ApiResponse;
import vn.edu.usth.hanoilens.shared.Ids;
import vn.edu.usth.hanoilens.shared.Principals;

@RestController
@RequestMapping("/v1/photos")
class PhotoController {

    private final MediaService mediaService;

    PhotoController(MediaService mediaService) {
        this.mediaService = mediaService;
    }

    @GetMapping("/{photoId}")
    ApiResponse<PhotoResponse> getPhoto(@AuthenticationPrincipal Jwt jwt, @PathVariable String photoId) {
        UUID userId = Principals.userId(jwt);
        UUID id = Ids.parseOrNotFound(photoId);
        return ApiResponse.of(mediaService.getPhoto(userId, id));
    }
}
