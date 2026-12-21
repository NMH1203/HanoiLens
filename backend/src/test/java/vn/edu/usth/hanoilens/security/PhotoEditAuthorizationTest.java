package vn.edu.usth.hanoilens.security;

import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;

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
 * Parameterized authorization &amp; BOLA matrix tests (T13 / SECURITY.md §4) covering all three
 * Task T48 photo editor endpoints:
 * <ul>
 *   <li>{@code GET /v1/stickers}</li>
 *   <li>{@code GET /v1/edit-presets}</li>
 *   <li>{@code POST /v1/photos/{photoId}/edits}</li>
 * </ul>
 */
class PhotoEditAuthorizationTest extends AuthorizationMatrixTestBase {

    @SpyBean
    private S3StorageAdapter storageAdapter;

    @Override
    protected List<AuthzCase> authorizationCases(TestActorContext ctx) {
        doReturn(Optional.empty()).when(storageAdapter).getObjectBytes(anyString(), anyLong());

        UUID destinationId = insertDestination("authz-edit-dst");
        UUID ownerVisitId = insertVisit(ctx.owner().id(), destinationId);
        UUID ownerPhotoId = insertReadyPhoto(ctx.owner().id(), ownerVisitId, destinationId);

        List<AuthzCase> cases = new ArrayList<>();

        // 1. GET /v1/stickers — authenticated only
        cases.add(new AuthzCase("GET /v1/stickers: anonymous rejected with 401",
                HttpMethod.GET, "/v1/stickers", null, Actor.ANONYMOUS, 401));
        cases.add(new AuthzCase("GET /v1/stickers: owner allowed",
                HttpMethod.GET, "/v1/stickers", null, Actor.OWNER, 200));
        cases.add(new AuthzCase("GET /v1/stickers: other user allowed",
                HttpMethod.GET, "/v1/stickers", null, Actor.OTHER_USER, 200));
        cases.add(new AuthzCase("GET /v1/stickers: admin allowed",
                HttpMethod.GET, "/v1/stickers", null, Actor.ADMIN, 200));

        // 2. GET /v1/edit-presets — authenticated only
        cases.add(new AuthzCase("GET /v1/edit-presets: anonymous rejected with 401",
                HttpMethod.GET, "/v1/edit-presets", null, Actor.ANONYMOUS, 401));
        cases.add(new AuthzCase("GET /v1/edit-presets: owner allowed",
                HttpMethod.GET, "/v1/edit-presets", null, Actor.OWNER, 200));
        cases.add(new AuthzCase("GET /v1/edit-presets: other user allowed",
                HttpMethod.GET, "/v1/edit-presets", null, Actor.OTHER_USER, 200));
        cases.add(new AuthzCase("GET /v1/edit-presets: admin allowed",
                HttpMethod.GET, "/v1/edit-presets", null, Actor.ADMIN, 200));

        // 3. POST /v1/photos/{photoId}/edits — private to photo owner (OTHER_USER & ADMIN -> 404, ANONYMOUS -> 401)
        String validEditBody = "{\"colorPreset\":\"HANOI_FILM\"}";
        cases.add(new AuthzCase(
                "POST /v1/photos/{photoId}/edits: anonymous rejected with 401",
                HttpMethod.POST,
                "/v1/photos/" + ownerPhotoId + "/edits",
                validEditBody,
                Actor.ANONYMOUS,
                401,
                Map.of("Idempotency-Key", "authz-edit-anon-" + UUID.randomUUID())));
        cases.add(new AuthzCase(
                "POST /v1/photos/{photoId}/edits: other user denied with 404 (BOLA)",
                HttpMethod.POST,
                "/v1/photos/" + ownerPhotoId + "/edits",
                validEditBody,
                Actor.OTHER_USER,
                404,
                Map.of("Idempotency-Key", "authz-edit-other-" + UUID.randomUUID())));
        cases.add(new AuthzCase(
                "POST /v1/photos/{photoId}/edits: admin denied on user-private photo with 404",
                HttpMethod.POST,
                "/v1/photos/" + ownerPhotoId + "/edits",
                validEditBody,
                Actor.ADMIN,
                404,
                Map.of("Idempotency-Key", "authz-edit-admin-" + UUID.randomUUID())));
        cases.add(new AuthzCase(
                "POST /v1/photos/{photoId}/edits: owner allowed with 202",
                HttpMethod.POST,
                "/v1/photos/" + ownerPhotoId + "/edits",
                validEditBody,
                Actor.OWNER,
                202,
                Map.of("Idempotency-Key", "authz-edit-owner-" + UUID.randomUUID())));

        return cases;
    }

    private UUID insertDestination(String slugPrefix) {
        UUID id = Ids.newId();
        jdbc.update("""
                INSERT INTO destinations (id, slug, name, district, geofence_type, center_lat, center_lng, radius_m,
                                          status, summary, area, is_featured)
                VALUES (?, ?, ?, 'Hoàn Kiếm', 'CIRCLE', 21.0287, 105.8524, 250, 'PUBLISHED',
                        'Authz edit heritage.', 'CENTRAL', false)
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
                java.sql.Timestamp.from(now),
                java.sql.Timestamp.from(now),
                "s3://hanoilens-media/photos/" + userId + "/derived/" + id + "/thumb.jpg",
                "s3://hanoilens-media/photos/" + userId + "/derived/" + id + "/preview.jpg");
        return id;
    }
}
