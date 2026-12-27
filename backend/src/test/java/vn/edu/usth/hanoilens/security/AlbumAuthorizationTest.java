package vn.edu.usth.hanoilens.security;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpMethod;
import vn.edu.usth.hanoilens.shared.Ids;

/**
 * Parameterized authorization &amp; BOLA matrix tests (T13 / SECURITY.md §4) covering Task T49
 * album and album-export endpoints:
 * <ul>
 *   <li>{@code GET /v1/albums}</li>
 *   <li>{@code POST /v1/albums}</li>
 *   <li>{@code GET /v1/albums/{albumId}}</li>
 *   <li>{@code PATCH /v1/albums/{albumId}}</li>
 *   <li>{@code POST /v1/albums/{albumId}/exports}</li>
 *   <li>{@code GET /v1/exports/{exportId}} (for an album export)</li>
 *   <li>{@code DELETE /v1/albums/{albumId}}</li>
 * </ul>
 */
class AlbumAuthorizationTest extends AuthorizationMatrixTestBase {

    @Override
    protected List<AuthzCase> authorizationCases(TestActorContext ctx) {
        UUID destinationId = insertDestination("authz-album-dst");
        UUID ownerVisitId = insertEndedVisit(ctx.owner().id(), destinationId);
        UUID ownerPhotoId = insertReadyPhoto(ctx.owner().id(), ownerVisitId, destinationId);
        UUID ownerAlbumId = insertReadyAlbum(ctx.owner().id(), ownerVisitId, ownerPhotoId);
        UUID ownerDeleteAlbumId = insertReadyAlbum(ctx.owner().id(), ownerVisitId, ownerPhotoId);
        UUID ownerExportId = insertReadyAlbumExport(ctx.owner().id(), ownerAlbumId);

        UUID otherVisitId = insertEndedVisit(ctx.otherUser().id(), destinationId);
        UUID otherPhotoId = insertReadyPhoto(ctx.otherUser().id(), otherVisitId, destinationId);

        List<AuthzCase> cases = new ArrayList<>();

        // 1. GET /v1/albums
        cases.add(new AuthzCase("GET /v1/albums: owner allowed",
                HttpMethod.GET, "/v1/albums", null, Actor.OWNER, 200));
        cases.add(new AuthzCase("GET /v1/albums: anonymous rejected with 401",
                HttpMethod.GET, "/v1/albums", null, Actor.ANONYMOUS, 401));

        // 2. POST /v1/albums
        String validCreateBody = """
                {"title":"Authz Album","visitIds":["%s"],"photoIds":["%s"],"layout":"TIMELINE","locationPrecision":"DESTINATION"}
                """.formatted(ownerVisitId, ownerPhotoId);
        cases.add(new AuthzCase("POST /v1/albums: owner allowed (202)",
                HttpMethod.POST, "/v1/albums", validCreateBody, Actor.OWNER, 202));
        cases.add(new AuthzCase("POST /v1/albums: anonymous rejected with 401",
                HttpMethod.POST, "/v1/albums", validCreateBody, Actor.ANONYMOUS, 401));
        cases.add(new AuthzCase("POST /v1/albums: other user using owner visit/photo denied with 404 (BOLA)",
                HttpMethod.POST, "/v1/albums", validCreateBody, Actor.OTHER_USER, 404));
        cases.add(new AuthzCase("POST /v1/albums: admin using owner visit/photo denied with 404 (BOLA)",
                HttpMethod.POST, "/v1/albums", validCreateBody, Actor.ADMIN, 404));
        cases.add(new AuthzCase("POST /v1/albums: owner tampering foreign photoId denied with 404 (BOLA)",
                HttpMethod.POST, "/v1/albums",
                """
                {"title":"Tamper","visitIds":["%s"],"photoIds":["%s"],"layout":"TIMELINE","locationPrecision":"DESTINATION"}
                """.formatted(ownerVisitId, otherPhotoId),
                Actor.PARENT_ID_TAMPERING, 404));

        // 3. GET /v1/albums/{albumId}
        cases.addAll(privateResourceMatrix(
                "GET /v1/albums/{albumId}",
                HttpMethod.GET,
                "/v1/albums/" + ownerAlbumId,
                null,
                200));

        // 4. PATCH /v1/albums/{albumId}
        cases.addAll(privateResourceMatrix(
                "PATCH /v1/albums/{albumId}",
                HttpMethod.PATCH,
                "/v1/albums/" + ownerAlbumId,
                "{\"title\":\"Updated Title\"}",
                200));
        cases.add(new AuthzCase("PATCH /v1/albums/{albumId}: foreign photoId denied with 404 (BOLA)",
                HttpMethod.PATCH,
                "/v1/albums/" + ownerAlbumId,
                "{\"photoIds\":[\"" + otherPhotoId + "\"]}",
                Actor.PARENT_ID_TAMPERING,
                404));

        // 5. POST /v1/albums/{albumId}/exports
        cases.addAll(privateResourceMatrix(
                "POST /v1/albums/{albumId}/exports",
                HttpMethod.POST,
                "/v1/albums/" + ownerAlbumId + "/exports",
                "{\"format\":\"PDF\"}",
                202));

        // 6. GET /v1/exports/{exportId} (album export)
        cases.addAll(privateResourceMatrix(
                "GET /v1/exports/{albumExportId}",
                HttpMethod.GET,
                "/v1/exports/" + ownerExportId,
                null,
                200));

        // 7. DELETE /v1/albums/{albumId} (dedicated album row so other cases remain intact)
        // Put non-owner/unauth denials before owner's 204 deletion!
        cases.add(new AuthzCase("DELETE /v1/albums/{albumId}: anonymous rejected with 401",
                HttpMethod.DELETE, "/v1/albums/" + ownerDeleteAlbumId, null, Actor.ANONYMOUS, 401));
        cases.add(new AuthzCase("DELETE /v1/albums/{albumId}: other user denied with 404 (BOLA)",
                HttpMethod.DELETE, "/v1/albums/" + ownerDeleteAlbumId, null, Actor.OTHER_USER, 404));
        cases.add(new AuthzCase("DELETE /v1/albums/{albumId}: admin denied with 404 (BOLA)",
                HttpMethod.DELETE, "/v1/albums/" + ownerDeleteAlbumId, null, Actor.ADMIN, 404));
        cases.add(new AuthzCase("DELETE /v1/albums/{albumId}: owner allowed (204)",
                HttpMethod.DELETE, "/v1/albums/" + ownerDeleteAlbumId, null, Actor.OWNER, 204));

        return cases;
    }

    private UUID insertDestination(String slugPrefix) {
        UUID id = Ids.newId();
        jdbc.update("""
                INSERT INTO destinations (id, slug, name, district, geofence_type, center_lat, center_lng, radius_m,
                                          status, summary, is_featured)
                VALUES (?, ?, ?, 'Hoàn Kiếm', 'CIRCLE', 21.0287, 105.8523, 250, 'PUBLISHED',
                        'Authz album test heritage.', false)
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
        jdbc.update("""
                INSERT INTO photos (id, user_id, visit_id, destination_id, original_asset_url,
                                    captured_at, location_precision, processing_status, processed_at,
                                    thumbnail_asset_url, preview_asset_url)
                VALUES (?, ?, ?, ?, ?, ?, 'DESTINATION', 'READY', ?, ?, ?)
                """, id, userId, visitId, destinationId,
                "s3://hanoilens-media/photos/" + userId + "/2026/12/" + id + ".jpg",
                Timestamp.from(now), Timestamp.from(now),
                "s3://hanoilens-media/photos/" + userId + "/derived/" + id + "/thumb.jpg",
                "s3://hanoilens-media/photos/" + userId + "/derived/" + id + "/preview.jpg");
        return id;
    }

    private UUID insertReadyAlbum(UUID userId, UUID visitId, UUID photoId) {
        UUID albumId = Ids.newId();
        Instant now = Instant.now();
        jdbc.update("""
                INSERT INTO albums (id, user_id, kind, title, layout, location_precision, status,
                                    created_at, updated_at, ready_at)
                VALUES (?, ?, 'JOURNEY', 'Authz Ready Album', 'TIMELINE', 'DESTINATION', 'READY', ?, ?, ?)
                """, albumId, userId, Timestamp.from(now), Timestamp.from(now), Timestamp.from(now));
        jdbc.update("INSERT INTO album_visits (album_id, visit_id, sort_order) VALUES (?, ?, 0)", albumId, visitId);
        jdbc.update("INSERT INTO album_photos (album_id, photo_id, visit_id, sort_order) VALUES (?, ?, ?, 0)",
                albumId, photoId, visitId);
        return albumId;
    }

    private UUID insertReadyAlbumExport(UUID userId, UUID albumId) {
        UUID exportId = Ids.newId();
        Instant now = Instant.now();
        jdbc.update("""
                INSERT INTO album_exports (id, album_id, user_id, format, status, exported_asset_url,
                                           requested_at, exported_at)
                VALUES (?, ?, ?, 'PDF', 'READY', ?, ?, ?)
                """, exportId, albumId, userId,
                "s3://hanoilens-media/albums/" + userId + "/exports/" + exportId + ".pdf",
                Timestamp.from(now), Timestamp.from(now));
        return exportId;
    }
}
