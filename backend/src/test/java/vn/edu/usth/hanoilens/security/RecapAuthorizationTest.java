package vn.edu.usth.hanoilens.security;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpMethod;
import vn.edu.usth.hanoilens.shared.Ids;

/**
 * Parameterized authorization &amp; BOLA matrix tests (T13 / SECURITY.md §4) covering Task T39
 * recap endpoints:
 * <ul>
 *   <li>{@code GET /v1/recaps}</li>
 *   <li>{@code GET /v1/recaps/{recapId}}</li>
 *   <li>{@code PATCH /v1/recaps/{recapId}}</li>
 *   <li>{@code POST /v1/recaps/{recapId}/regenerate}</li>
 * </ul>
 */
class RecapAuthorizationTest extends AuthorizationMatrixTestBase {

    @Override
    protected List<AuthzCase> authorizationCases(TestActorContext ctx) {
        UUID destinationId = insertDestination("authz-recap-dst");
        UUID ownerVisitId = insertEndedVisit(ctx.owner().id(), destinationId);
        UUID ownerPhotoId = insertReadyPhoto(ctx.owner().id(), ownerVisitId, destinationId);
        UUID ownerRecapId = insertReadyRecap(ctx.owner().id(), ownerVisitId, ownerPhotoId);

        UUID otherVisitId = insertEndedVisit(ctx.otherUser().id(), destinationId);
        UUID otherPhotoId = insertReadyPhoto(ctx.otherUser().id(), otherVisitId, destinationId);

        List<AuthzCase> cases = new ArrayList<>();

        // 1. GET /v1/recaps
        cases.add(new AuthzCase("GET /v1/recaps: owner allowed",
                HttpMethod.GET, "/v1/recaps", null, Actor.OWNER, 200));
        cases.add(new AuthzCase("GET /v1/recaps: anonymous rejected with 401",
                HttpMethod.GET, "/v1/recaps", null, Actor.ANONYMOUS, 401));

        // 2. GET /v1/recaps/{recapId}
        cases.addAll(privateResourceMatrix(
                "GET /v1/recaps/{recapId}",
                HttpMethod.GET,
                "/v1/recaps/" + ownerRecapId,
                null,
                200));

        // 3. PATCH /v1/recaps/{recapId}
        cases.addAll(privateResourceMatrix(
                "PATCH /v1/recaps/{recapId}",
                HttpMethod.PATCH,
                "/v1/recaps/" + ownerRecapId,
                "{\"title\":\"Morning walk\",\"note\":\"Lovely morning\"}",
                200));

        // Nested ID tampering: owner tries to attach another user's photoId -> 404 (BOLA)
        cases.add(new AuthzCase(
                "PATCH /v1/recaps/{recapId}: foreign photoId denied with 404 (BOLA)",
                HttpMethod.PATCH,
                "/v1/recaps/" + ownerRecapId,
                "{\"photoIds\":[\"" + otherPhotoId + "\"]}",
                Actor.PARENT_ID_TAMPERING,
                404));

        // 4. POST /v1/recaps/{recapId}/regenerate (AuthorizationMatrixTestBase supplies Idempotency-Key for POST)
        cases.addAll(privateResourceMatrix(
                "POST /v1/recaps/{recapId}/regenerate",
                HttpMethod.POST,
                "/v1/recaps/" + ownerRecapId + "/regenerate",
                null,
                202));

        return cases;
    }

    private UUID insertDestination(String slugPrefix) {
        UUID id = Ids.newId();
        jdbc.update("""
                INSERT INTO destinations (id, slug, name, district, geofence_type, center_lat, center_lng, radius_m,
                                          status, summary, area, is_featured)
                VALUES (?, ?, ?, 'Hoàn Kiếm', 'CIRCLE', 21.0287, 105.8523, 250, 'PUBLISHED',
                        'Authz recap test heritage.', 'CENTRAL', false)
                """, id, slugPrefix + "-" + id, "Heritage " + slugPrefix);
        return id;
    }

    private UUID insertEndedVisit(UUID userId, UUID destinationId) {
        UUID id = Ids.newId();
        jdbc.update("""
                INSERT INTO visits (id, user_id, destination_id, status, location_precision, started_at, ended_at)
                VALUES (?, ?, ?, 'ENDED', 'DESTINATION', now() - interval '20 minutes', now())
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
                VALUES (?, ?, ?, ?, ?, ?, 'DESTINATION', 'READY', ?, ?, ?)
                """, id, userId, visitId, destinationId, originalUri,
                Timestamp.from(now), Timestamp.from(now), thumbUri, previewUri);
        return id;
    }

    private UUID insertReadyRecap(UUID userId, UUID visitId, UUID photoId) {
        UUID recapId = Ids.newId();
        Instant now = Instant.now();
        jdbc.update("""
                INSERT INTO recaps (id, user_id, visit_id, recap_type, summary_text, generated_at, status, created_at)
                VALUES (?, ?, ?, 'JOURNEY', 'Journey recap summary.', ?, 'READY', ?)
                """, recapId, userId, visitId, Timestamp.from(now), Timestamp.from(now));
        jdbc.update("""
                INSERT INTO recap_photos (recap_id, photo_id, sort_order)
                VALUES (?, ?, 1)
                """, recapId, photoId);
        return recapId;
    }
}
