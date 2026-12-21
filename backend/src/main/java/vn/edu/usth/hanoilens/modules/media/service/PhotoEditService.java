package vn.edu.usth.hanoilens.modules.media.service;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.usth.hanoilens.modules.media.dto.MediaDtos.CaptionLayerDto;
import vn.edu.usth.hanoilens.modules.media.dto.MediaDtos.CropDto;
import vn.edu.usth.hanoilens.modules.media.dto.MediaDtos.PhotoEditRequest;
import vn.edu.usth.hanoilens.modules.media.dto.MediaDtos.PhotoVariantResponse;
import vn.edu.usth.hanoilens.modules.media.dto.MediaDtos.StickerLayerDto;
import vn.edu.usth.hanoilens.modules.media.entity.Photo;
import vn.edu.usth.hanoilens.modules.media.entity.PhotoVariant;
import vn.edu.usth.hanoilens.modules.media.repository.PhotoRepository;
import vn.edu.usth.hanoilens.modules.media.repository.PhotoVariantRepository;
import vn.edu.usth.hanoilens.modules.media.service.EditCatalogueService.ResolvedSticker;
import vn.edu.usth.hanoilens.modules.visit.VisitApi;
import vn.edu.usth.hanoilens.shared.ApiException;
import vn.edu.usth.hanoilens.shared.Ids;

/**
 * Validates non-destructive edit recipes (including landmark stamp unlock checks) and queues
 * asynchronous server-side variant rendering without mutating the immutable original photo (T48).
 */
@Service
@Transactional
public class PhotoEditService {

    private static final double CROP_BOUND_EPSILON = 1e-6;

    private final PhotoRepository photos;
    private final PhotoVariantRepository photoVariants;
    private final EditCatalogueService catalogueService;
    private final VisitApi visitApi;
    private final ApplicationEventPublisher events;

    public PhotoEditService(
            PhotoRepository photos,
            PhotoVariantRepository photoVariants,
            EditCatalogueService catalogueService,
            VisitApi visitApi,
            ApplicationEventPublisher events) {
        this.photos = photos;
        this.photoVariants = photoVariants;
        this.catalogueService = catalogueService;
        this.visitApi = visitApi;
        this.events = events;
    }

    public PhotoVariantResponse createPhotoEdit(UUID userId, UUID photoId, PhotoEditRequest request) {
        Photo photo = photos.findByIdAndUserId(photoId, userId)
                .orElseThrow(() -> ApiException.notFound("Photo not found."));

        if (Photo.STATUS_FAILED.equals(photo.getProcessingStatus())) {
            throw ApiException.conflict("INVALID_PHOTO_STATE",
                    "Cannot create edit variants for a photo that failed processing.");
        }

        PhotoEditRequest recipe = request != null
                ? request
                : new PhotoEditRequest(null, null, null, null, null, null);
        validateRecipe(userId, recipe);

        UUID variantId = Ids.newId();
        PhotoVariant variant = new PhotoVariant(
                variantId,
                photo.getId(),
                userId,
                PhotoVariant.KIND_EDIT,
                PhotoVariant.STATUS_PENDING,
                recipe,
                Instant.now());
        photoVariants.save(variant);

        events.publishEvent(new PhotoEditRequested(
                variant.getId(),
                photo.getId(),
                userId,
                photo.getOriginalAssetUrl(),
                recipe));

        return new PhotoVariantResponse(variant.getId(), variant.getKind(), variant.getStatus(), null);
    }

    private void validateRecipe(UUID userId, PhotoEditRequest recipe) {
        CropDto crop = recipe.crop();
        if (crop != null) {
            if (crop.x() + crop.width() > 1.0 + CROP_BOUND_EPSILON) {
                throw ApiException.invalidField("crop.width", "x + width must not exceed 1.0.");
            }
            if (crop.y() + crop.height() > 1.0 + CROP_BOUND_EPSILON) {
                throw ApiException.invalidField("crop.height", "y + height must not exceed 1.0.");
            }
        }

        if (recipe.colorPreset() != null && !recipe.colorPreset().isBlank()
                && !catalogueService.isValidColorPreset(recipe.colorPreset())) {
            throw ApiException.invalidField("colorPreset", "Unknown colorPreset ID.");
        }

        List<CaptionLayerDto> captions = recipe.captions();
        if (captions != null) {
            for (int i = 0; i < captions.size(); i++) {
                CaptionLayerDto caption = captions.get(i);
                if (catalogueService.resolveCaptionFontResource(caption.fontId()).isEmpty()) {
                    throw ApiException.invalidField("captions[" + i + "].fontId", "Unknown caption fontId.");
                }
            }
        }

        List<StickerLayerDto> stickers = recipe.stickers();
        if (stickers != null && !stickers.isEmpty()) {
            Set<UUID> unlockedLandmarks = null;
            for (int i = 0; i < stickers.size(); i++) {
                final int stickerIndex = i;
                StickerLayerDto layer = stickers.get(i);
                ResolvedSticker resolved = catalogueService.resolveSticker(layer.stickerId())
                        .orElseThrow(() -> ApiException.invalidField(
                                "stickers[" + stickerIndex + "].stickerId", "Unknown stickerId."));
                if (layer.text() != null && !layer.text().isBlank() && !resolved.allowsText()) {
                    throw ApiException.invalidField(
                            "stickers[" + i + "].text", "This sticker does not accept custom text.");
                }
                if (resolved.landmarkId() != null) {
                    if (unlockedLandmarks == null) {
                        unlockedLandmarks = visitApi.findAllUnlockedLandmarkIds(userId);
                    }
                    if (!unlockedLandmarks.contains(resolved.landmarkId())) {
                        throw ApiException.unprocessable("STICKER_NOT_AVAILABLE",
                                "Unlock this landmark before using its stamp sticker.");
                    }
                }
            }
        }
    }
}
