package vn.edu.usth.hanoilens.security;

import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.http.HttpMethod;
import vn.edu.usth.hanoilens.modules.media.adapter.S3StorageAdapter;
import vn.edu.usth.hanoilens.shared.Ids;

/**
 * Parameterized authorization &amp; BOLA matrix tests (T13 / SECURITY.md §4) covering Task T40
 * photo export endpoints:
 * <ul>
 *   <li>{@code POST /v1/photos/{photoId}/exports} (including cross-user {@code sourceVariantId} tampering)</li>
 *   <li>{@code GET /v1/exports/{exportId}}</li>
 * </ul>
 */
class PhotoExportAuthorizationTest extends AuthorizationMatrixTestBase {

    @SpyBean
    private S3StorageAdapter storageAdapter;

    @Override
    protected List<AuthzCase> authorizationCases(TestActorContext ctx) {
        doReturn(Optional.empty()).when(storageAdapter).getObjectBytes(anyString(), anyLong());

        UUID destinationId = insertDestination("authz-export-dst");
        UUID ownerVisitId = insertVisit(ctx.owner().id(), destinationId);
        UUID ownerPhotoId = insertReadyPhoto(ctx.owner().id(), ownerVisitId, destinationId);
        UUID ownerExportId = insertReadyExport(ownerPhotoId, ctx.owner().id());

        UUID otherVisitId = insertVisit(ctx.otherUser().id(), destinationId);
        UUID otherPhotoId = insertReadyPhoto(ctx.otherUser().id(), otherVisitId, destinationId);
        UUID foreignVariantId = insertReadyVariant(otherPhotoId, ctx.otherUser().id());

        List<AuthzCase> cases = new ArrayList<>();

        // 1. POST /v1/photos/{photoId}/exports
        String validBody = "{\"style\":\"POSTCARD\",\"fields\":[\"DESTINATION\"],\"locationPrecision\":\"DESTINATION\",\"format\":\"JPEG\"}";
        cases.add(new AuthzCase(
                "POST /v1/photos/{photoId}/exports: anonymous rejected with 401",
                HttpMethod.POST,
                "/v1/photos/" + ownerPhotoId + "/exports",
                validBody,
                Actor.ANONYMOUS,
                401,
                Map.of("Idempotency-Key", "authz-exp-anon-" + UUID.randomUUID())));
        cases.add(new AuthzCase(
                "POST /v1/photos/{photoId}/exports: other user denied with 404 (BOLA)",
                HttpMethod.POST,
                "/v1/photos/" + ownerPhotoId + "/exports",
                validBody,
                Actor.OTHER_USER,
                404,
                Map.of("Idempotency-Key", "authz-exp-other-" + UUID.randomUUID())));
        cases.add(new AuthzCase(
                "POST /v1/photos/{photoId}/exports: admin denied on user-private photo with 404",
                HttpMethod.POST,
                "/v1/photos/" + ownerPhotoId + "/exports",
                validBody,
                Actor.ADMIN,
                404,
                Map.of("Idempotency-Key", "authz-exp-admin-" + UUID.randomUUID())));
        cases.add(new AuthzCase(
                "POST /v1/photos/{photoId}/exports: owner passing another user's sourceVariantId denied with 404",
                HttpMethod.POST,
                "/v1/photos/" + ownerPhotoId + "/exports",
                "{\"sourceVariantId\":\"" + foreignVariantId + "\",\"style\":\"POSTCARD\",\"locationPrecision\":\"DESTINATION\",\"format\":\"JPEG\"}",
                Actor.PARENT_ID_TAMPERING,
                404,
                Map.of("Idempotency-Key", "authz-exp-tamper-" + UUID.randomUUID())));
        cases.add(new AuthzCase(
                "POST /v1/photos/{photoId}/exports: owner allowed with 202",
                HttpMethod.POST,
                "/v1/photos/" + ownerPhotoId + "/exports",
                validBody,
                Actor.OWNER,
                202,
                Map.of("Idempotency-Key", "authz-exp-owner-" + UUID.randomUUID())));

        // 2. GET /v1/exports/{exportId}
        cases.addAll(privateResourceMatrix(
                "GET /v1/exports/{exportId}",
                HttpMethod.GET,
                "/v1/exports/" + ownerExportId,
                null,
                200));

        return cases;
    }

    private UUID insertDestination(String slugPrefix) {
        UUID id = Ids.newId();
        jdbc.update("""
                INSERT INTO destinations (id, slug, name, district, geofence_type, center_lat, center_lng, radius_m,
                                          status, summary, area, is_featured)
                VALUES (?, ?, ?, 'Hoàn Kiếm', 'CIRCLE', 21.0287, 105.8524, 250, 'PUBLISHED',
                        'Authz export heritage.', 'CENTRAL', false)
                """, id, slugPrefix + "-" + id, "Heritage " + slugPrefix);
        return id;
    }

    private UUID insertVisit(UUID userId, UUID destinationId) {
        UUID id = Ids.newId();
        jdbc.update("""
                INSERT INTO visits (id, user_id, destination_id, status, location_precision, started_at)
                VALUES (?, ?, ?, 'ACTIVE', 'DESTINATION', now())
                """, id, userId, destinationId);
        return id;
    }

    private UUID insertReadyPhoto(UUID userId, UUID visitId, UUID destinationId) {
        UUID id = Ids.newId();
        Instant now = Instant.now();
        jdbc.update("""
                INSERT INTO photos (id, user_id, visit_id, destination_id, original_asset_url,
                                    captured_at, location_precision, processing_status, processed_at,
                                    thumbnail_asset_url, preview_asset_url)
                VALUES (?, ?, ?, ?, ?, ?, 'DESTINATION', 'READY', ?, ?, ?)
                """,
                id,
                userId,
                visitId,
                destinationId,
                "s3://hanoilens-media/photos/" + userId + "/2026/12/" + id + ".jpg",
                Timestamp.from(now),
                Timestamp.from(now),
                "s3://hanoilens-media/photos/" + userId + "/derived/" + id + "/thumb.jpg",
                "s3://hanoilens-media/photos/" + userId + "/derived/" + id + "/preview.jpg");
        return id;
    }

    private UUID insertReadyVariant(UUID photoId, UUID userId) {
        UUID id = Ids.newId();
        jdbc.update("""
                INSERT INTO photo_variants (id, photo_id, user_id, kind, status, asset_url, edit_recipe, created_at, processed_at)
                VALUES (?, ?, ?, 'EDIT', 'READY', ?, '{}'::jsonb, now(), now())
                """, id, photoId, userId, "s3://hanoilens-media/photos/" + userId + "/derived/" + photoId + "/edit-" + id + ".jpg");
        return id;
    }

    private UUID insertReadyExport(UUID photoId, UUID userId) {
        UUID id = Ids.newId();
        jdbc.update("""
                INSERT INTO photo_exports (id, photo_id, user_id, exported_asset_url, stamp_style, location_display,
                                           fields, location_precision, format, quality, status, requested_at, exported_at)
                VALUES (?, ?, ?, ?, 'POSTCARD', 'Hoàn Kiếm, Hà Nội', '["DISTRICT"]'::jsonb,
                        'DISTRICT', 'JPEG', 90, 'READY', now(), now())
                """, id, photoId, userId, "s3://hanoilens-media/photos/" + userId + "/exports/" + id + ".jpg");
        return id;
    }
}
