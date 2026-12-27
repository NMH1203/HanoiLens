# backend/

Java 17 + Spring Boot 3.x **modular monolith** (Spring Modulith): one JVM process, one artifact, one PostgreSQL database (PostGIS + pgvector).

**Folder owner:** Lê Bá Tiệp (`@lebatiep`) — reviews and merges every change under `backend/` (see `.github/CODEOWNERS`).

## Scope

- Seven modules in `vn.edu.usth.hanoilens.modules.*`: `identity`, `profile`, `destination`, `event`, `visit`, `media`, `recap`. They are source-code boundaries, never separate services.
- Cross-module work only through a published application-service interface or a Spring Modulith event; each table has one owning module.
- REST API under `/v1`, contract in [docs/API.md](../docs/API.md).
- Keep `ApplicationModules.of(HanoiLensApplication.class).verify()` as a passing architecture test.

## Read first

- [docs/ARCHITECTURE.md](../docs/ARCHITECTURE.md) — modules, data ownership, flows
- [docs/SECURITY.md](../docs/SECURITY.md) — auth, uploads, location/EXIF privacy
- [docs/PROJECT_STRUCTURE_AND_NAMING.md](../docs/PROJECT_STRUCTURE_AND_NAMING.md) — package layout and naming
- [docs/GIT_WORKFLOW.md](../docs/GIT_WORKFLOW.md) — branches, commits, pull requests

The backend implementation includes the identity, destination, event, visit, and media upload flows. Albums, photo processing/exports, recognition, and historical RAG remain under development.

## Local database

PostgreSQL 16 + PostGIS 3.4 + pgvector in Docker (`docker/postgres/Dockerfile`):

```bash
cd backend
cp .env.example .env                                        # local-only credentials
docker compose up -d db                                     # localhost:5432, db/user `hanoilens`
docker compose --profile migrate run --rm flyway migrate    # apply migrations without the Spring app
docker compose --profile migrate run --rm flyway info       # show applied versions
docker compose down -v                                      # stop and wipe local data
```

## Database migrations (Flyway)

Files live in `src/main/resources/db/migration/`, one per owner, ordered by foreign keys. They implement the model in [docs/Hanoi_Lens_Database.md](../docs/Hanoi_Lens_Database.md) minus `photo_tips` (removed by ADR 010), plus the tables required by [docs/SECURITY.md](../docs/SECURITY.md) (`refresh_tokens`, `upload_sessions`, `idempotency_keys`, `admin_audit_logs`).

| File | Owner | Tables |
|---|---|---|
| `V1__identity_and_profile.sql` | Lê Bá Tiệp | extensions (`postgis`, `vector`), `users` (account + profile), `refresh_tokens`, `idempotency_keys`, `admin_audit_logs` |
| `V2__destination_and_landmarks.sql` | Lê Hiền Anh | `destinations`, `landmarks`, `artifacts`, `reference_images` |
| `V3__visit_event_and_reward.sql` | Lê Bá Ninh | `cultural_events`, `journeys`, `journey_landmark_visits`, `stamps`, `user_stamps`, `rewards`, `user_rewards` |
| `V4__media_and_recap.sql` | Lương Quỳnh Anh | `photos`, `upload_sessions`, `photo_exports`, `recaps`, `recap_photos`, `recognition_results` |
| `V5__knowledge_and_rag.sql` | Nguyễn Minh Lương | `knowledge_chunks` (`vector(768)` + HNSW cosine), `qa_conversations`, `qa_messages` |
| `V6__processing_status_and_event_ingestion.sql` | Quỳnh Anh, Ninh | `photos`/`photo_exports`/`recaps` processing `status`, `event_sources`, `event_imports`, dedupe + review columns on `cultural_events` |
| `V7__visit_arrival_and_destination_catalogue.sql` | Ninh, Hiền Anh, Tiệp | `LocationPrecision` values, visit `CANCELLED` state, `arrival_checks`, destination catalogue columns |
| `V8__destination_and_landmark_geometry.sql` | Lê Hiền Anh | `destinations.boundary_geom` limited to valid POLYGON/MULTIPOLYGON, `landmarks.location_geom` (POINT) |
| `V9__seed_hanoi_heritage_destinations.sql` | Lê Hiền Anh | seed: 9 published Hanoi heritage destinations (CIRCLE geofence + boundary) and 35 landmarks with positions |
| `V10__destination_nearby_indexes.sql` | Lê Hiền Anh | GIST index on `boundary_geom::geography` and an index on circle radii, used by `GET /destinations/nearby` |

A merged file is never edited — changes go into a new `V6__…` file. When the Spring Boot skeleton is added, include `org.flywaydb:flyway-core` and `org.flywaydb:flyway-database-postgresql`; Spring Boot runs these migrations on startup (`spring.flyway.enabled=true` is the default).

## Run and test

```bash
cd backend
cp .env.example .env                    # local-only credentials and S3 config
docker compose up -d                    # PostgreSQL, MinIO, bucket init, AI runtime (8001), and Spring Boot backend (8080) in one `hanoilens` stack
# Or run only infrastructure in Docker and start Spring Boot locally:
docker compose up -d db minio createbuckets
mvn spring-boot:run                     # Flyway migrates, Hibernate only validates (ddl-auto=validate)
mvn test                                # needs Docker: Testcontainers uses image hanoilens/postgres-postgis-pgvector:16-3.4
                                        # (run `docker compose build db` once), or set HANOILENS_TEST_DB_URL
                                        # (+ _USER / _PASSWORD) to use an existing empty database
```

To run the live MinIO integration tests against local MinIO storage:
```bash
docker compose up -d minio createbuckets
mvn "-Dhanoilens.minio.required=true" "-Dtest=MinioLiveIntegrationTest" test
```

The live MinIO tests are skipped by the general test suite when MinIO is unavailable. The command above makes MinIO mandatory so the test cannot silently pass without exercising a real presigned PUT.

Configuration comes from environment variables (`DB_URL`, `DB_USER`, `DB_PASSWORD`, `JWT_SECRET`, `S3_ENDPOINT`, `S3_BUCKET_NAME` — `JWT_SECRET` must be at least 32 bytes and **must** be overridden outside local development).

## Implemented API (`/v1`)

| Module | Endpoints |
|---|---|
| identity | `POST /auth/register`, `/auth/login`, `/auth/refresh`, `/auth/logout` (Argon2id, 15-minute JWT, rotating hashed refresh tokens, reuse detection, login rate limit) |
| profile | `GET /me`, `PATCH /me` |
| destination | `GET /destinations`, `/destinations/nearby`, `/destinations/{id}`, `/destinations/{id}/landmarks`, `GET /landmarks/{id}`, `POST /destinations/{id}/arrival-checks` (PostGIS, no coordinates stored) |
| event | `GET /events`, `GET /events/{id}` (APPROVED only) |
| visit | `POST /visits`, `GET /visits`, `/visits/active`, `/visits/{id}`, `POST /visits/{id}/pause\|resume\|end\|cancel`, `PUT /visits/{id}/landmarks/{landmarkId}` (Idempotency-Key, stamps and rewards computed server-side) |
| recap | `GET /recaps`, `GET /recaps/{id}`, `PATCH /recaps/{id}`, `POST /recaps/{id}/regenerate`, `GET /albums`, `POST /albums`, `GET /albums/{id}`, `PATCH /albums/{id}`, `DELETE /albums/{id}`, `POST /albums/{id}/exports`, `GET /exports/{id}` (T39/T49: honors `users.auto_journey_album` on `POST /visits/{id}/end`, creates `PENDING` via savepoint and persists `visits.auto_recap_pending` if insert fails so `RecapRecoveryService` recovers missing creations and interrupted fenced claims without duplicates, waits briefly for in-flight `PROCESSING` photos and auto-refreshes unedited `READY` recaps on late `PhotoReady`, selects sharpest non-duplicate photos using Laplacian sharpness + 64-bit dHash, enriches narratives with approved cultural events + Model 2 RAG with offline fallback, supports user-composed multi-heritage `JOURNEY` albums with async layout composition, read-only `DESTINATION` album projections, EXIF-free `JPEG_ZIP` and Vietnamese-Unicode `PDF` exports respecting `locationPrecision`, claim-fenced `AlbumRecoveryService`, post-commit derived export cleanup preserving original photos, and BOLA-scoped ownership checks via `VisitApi`/`MediaApi`) |
| media | `POST /media/uploads`, `POST /media/uploads/{id}/complete`, `GET /photos/{id}`, `GET /visits/{visitId}/photos`, `PATCH /photos/{id}`, `DELETE /photos/{id}`, `POST /photos/{id}/edits`, `POST /photos/{id}/exports`, `GET /exports/{id}`, `GET /stickers`, `GET /edit-presets` (T22/T23/T24/T40/T47/T48: presigned single-PUT upload, 5–10m expiry, server-generated unguessable S3 keys, idempotent completion, BOLA scoping, post-commit bounded-read validation, async orientation-normalized EXIF-stripped thumbnail/preview generation, capture-order keyset pagination, `LocationPrecision` projection & anti-escalation, non-destructive server-side photo edit variants on `READY` photos, watermarked Journey Stamp photo exports with 100% EXIF GPS/device stripping and short-lived presigned download URLs, fenced recovery for interrupted edit/export jobs, and post-commit S3 delete cleanup) |

Media validation & processing (`T23`/`T24`): upload processing follows the staged pipeline `PhotoUploaded` → T23 validation (`PhotoUploadValidationListener`) → `PhotoValidated` → asynchronous T24 processing (`PhotoProcessingListener` on `mediaTaskExecutor`). T23 validates uploaded files as JPEG or PNG using magic bytes, fully decodes each image, enforces byte/dimension/pixel limits (`25 MB`, `10000x10000`, `40 MP`) before processing, and rejects malformed, truncated, polyglot, or decompression-bomb files — transitioning invalid uploads to `FAILED` with a safe machine `errorCode` (`TOO_LARGE`, `UNSUPPORTED_MEDIA_TYPE`, `IMAGE_DIMENSIONS_EXCEEDED`, `INVALID_IMAGE`, `OBJECT_NOT_FOUND`, `STORAGE_READ_FAILED`, `PROCESSING_FAILED`) and triggering best-effort deletion of the rejected S3 object. Valid uploads emit `PhotoValidated` and are processed asynchronously to normalize EXIF orientation (1–8), resize into clean RGB `thumb.jpg` (`<= 400px`) and `preview.jpg` (`<= 1280px`) variants under separate derived keys with 100% GPS/device EXIF stripped, transition to `READY` without modifying the immutable original, and return short-lived presigned GET URLs on `GET /v1/photos/{id}`. Operational note: `mediaTaskExecutor` uses `CallerRunsPolicy` for MVP backpressure when the queue saturates (so overflow runs on the event-publishing thread rather than dropping work); durable outbox / stuck-job recovery across abrupt JVM restarts is tracked post-MVP using `idx_photos_processing_status`.

Not implemented yet: `/events/nearby` and monthly scheduled recaps.

The module layout follows `docs/PROJECT_STRUCTURE_AND_NAMING.md`.
