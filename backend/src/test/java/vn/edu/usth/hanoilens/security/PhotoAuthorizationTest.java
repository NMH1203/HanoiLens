package vn.edu.usth.hanoilens.security;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doNothing;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.http.HttpMethod;
import vn.edu.usth.hanoilens.modules.media.adapter.S3StorageAdapter;
import vn.edu.usth.hanoilens.shared.Ids;

/**
 * Parameterized authorization & BOLA matrix tests (T13 / SECURITY.md §4) covering all four
 * Task T47 photo management endpoints:
 * <ul>
 *   <li>{@code GET /v1/photos/{photoId}}</li>
 *   <li>{@code GET /v1/visits/{visitId}/photos}</li>
 *   <li>{@code PATCH /v1/photos/{photoId}}</li>
 *   <li>{@code DELETE /v1/photos/{photoId}}</li>
 * </ul>
 */
class PhotoAuthorizationTest extends AuthorizationMatrixTestBase {

    @SpyBean
    private S3StorageAdapter storageAdapter;

    @Override
    protected List<AuthzCase> authorizationCases(TestActorContext ctx) {
        doNothing().when(storageAdapter).deleteObject(any());

        UUID destinationA = insertDestination("authz-dst-a");
        UUID destinationB = insertDestination("authz-dst-b");
        UUID foreignLandmarkId = insertLandmark(destinationB, "Foreign Landmark");
        UUID ownerVisitId = insertVisit(ctx.owner().id(), destinationA);
        UUID ownerPhotoId = insertReadyPhoto(ctx.owner().id(), ownerVisitId, destinationA);
        UUID deletablePhotoId = insertReadyPhoto(ctx.owner().id(), ownerVisitId, destinationA);

        List<AuthzCase> cases = new ArrayList<>();

        // 1. GET /v1/photos/{photoId}
        cases.addAll(privateResourceMatrix(
                "GET /v1/photos/{photoId}",
                HttpMethod.GET,
                "/v1/photos/" + ownerPhotoId,
                null,
                200));

        // 2. GET /v1/visits/{visitId}/photos
        cases.addAll(privateResourceMatrix(
                "GET /v1/visits/{visitId}/photos",
                HttpMethod.GET,
                "/v1/visits/" + ownerVisitId + "/photos",
                null,
                200));

        // 3. PATCH /v1/photos/{photoId}
        cases.addAll(privateResourceMatrix(
                "PATCH /v1/photos/{photoId}",
                HttpMethod.PATCH,
                "/v1/photos/" + ownerPhotoId,
                "{\"caption\":\"Morning light\"}",
                200));

        // Parent-ID tampering: owner attempts to bind a landmark belonging to another destination
        cases.add(new AuthzCase(
                "PATCH /v1/photos/{photoId}: cross-destination landmarkId rejected with 422",
                HttpMethod.PATCH,
                "/v1/photos/" + ownerPhotoId,
                "{\"landmarkId\":\"" + foreignLandmarkId + "\"}",
                Actor.PARENT_ID_TAMPERING,
                422));

        // 4. DELETE /v1/photos/{photoId} — non-owner/anonymous cases run against ownerPhotoId;
        // owner delete runs on a dedicated photo so earlier GET/PATCH assertions stay deterministic.
        cases.add(new AuthzCase(
                "DELETE /v1/photos/{photoId}: other user denied with 404 (BOLA)",
                HttpMethod.DELETE,
                "/v1/photos/" + deletablePhotoId,
                null,
                Actor.OTHER_USER,
                404));
        cases.add(new AuthzCase(
                "DELETE /v1/photos/{photoId}: admin denied on user-private resource with 404",
                HttpMethod.DELETE,
                "/v1/photos/" + deletablePhotoId,
                null,
                Actor.ADMIN,
                404));
        cases.add(new AuthzCase(
                "DELETE /v1/photos/{photoId}: anonymous rejected with 401",
                HttpMethod.DELETE,
                "/v1/photos/" + deletablePhotoId,
                null,
                Actor.ANONYMOUS,
                401));
        cases.add(new AuthzCase(
                "DELETE /v1/photos/{photoId}: owner allowed",
                HttpMethod.DELETE,
                "/v1/photos/" + deletablePhotoId,
                null,
                Actor.OWNER,
                204));

        return cases;
    }

    private UUID insertDestination(String slugPrefix) {
        UUID id = Ids.newId();
        jdbc.update("""
                INSERT INTO destinations (id, slug, name, district, geofence_type, center_lat, center_lng, radius_m,
                                          status, summary, area, is_featured)
                VALUES (?, ?, ?, 'Ba Đình', 'CIRCLE', 21.0352, 105.8403, 250, 'PUBLISHED',
                        'Authz test heritage.', 'CENTRAL', false)
                """, id, slugPrefix + "-" + id, "Heritage " + slugPrefix);
        return id;
    }

    private UUID insertLandmark(UUID destinationId, String name) {
        UUID id = Ids.newId();
        jdbc.update("""
                INSERT INTO landmarks (id, destination_id, name, is_checkpoint, location_geom)
                VALUES (?, ?, ?, true, ST_SetSRID(ST_MakePoint(105.8410, 21.0360), 4326))
                """, id, destinationId, name);
        return id;
    }

    private UUID insertVisit(UUID userId, UUID destinationId) {
        UUID id = Ids.newId();
        jdbc.update("""
                INSERT INTO visits (id, user_id, destination_id, status, location_precision, started_at)
                VALUES (?, ?, ?, 'ACTIVE', 'EXACT', now())
                """, id, userId, destinationId);
        return id;
    }

    private UUID insertReadyPhoto(UUID userId, UUID visitId, UUID destinationId) {
        UUID id = Ids.newId();
        Instant now = Instant.now();
        String originalUri = "s3://hanoilens-media/photos/" + userId + "/2026/12/" + id + ".jpg";
        String thumbUri = "s3://hanoilens-media/photos/" + userId + "/derived/" + id + "/thumb.jpg";
        String previewUri = "s3://hanoilens-media/photos/" + userId + "/derived/" + id + "/preview.jpg";
        jdbc.update("""
                INSERT INTO photos (id, user_id, visit_id, destination_id, original_asset_url,
                                    captured_at, location_precision, processing_status, processed_at,
                                    thumbnail_asset_url, preview_asset_url)
                VALUES (?, ?, ?, ?, ?, ?, 'EXACT', 'READY', ?, ?, ?)
                """, id, userId, visitId, destinationId, originalUri,
                java.sql.Timestamp.from(now), java.sql.Timestamp.from(now), thumbUri, previewUri);
        return id;
    }
}
