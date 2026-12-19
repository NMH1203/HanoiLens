# android/

Native Android client target: Java + XML layouts, MVVM, ViewBinding, CameraX, Retrofit/OkHttp, Room. The app includes the navigation shell, authentication, Explore & Directions/Arrival flow, Visit shell, CameraX capture/upload pipeline, AI landmark recognition/historical chat, and Room-backed offline caches; remaining feature screens are added incrementally by task.

**Folder owner:** Lương Quỳnh Anh (`@qual05`) — reviews and merges every change under `android/` (see `.github/CODEOWNERS`).

## Scope

- Screens follow [docs/flows/user-flow.md](../docs/flows/user-flow.md): Explore Hanoi (home), Heritage preview, Heritage explore page, Visit map, Landmark info + AI chat, Stamp collection, Travel journal.
- The app talks only to the backend `/v1` API, never to the AI runtime.
- Live position stays on the device; exact coordinates are never written to logs, `SharedPreferences` or local databases.

## Read first

- [docs/HANOI_LENS_PRODUCT_BRIEF.md](../docs/HANOI_LENS_PRODUCT_BRIEF.md) — product behavior
- [docs/API.md](../docs/API.md) — REST contract
- [docs/PROJECT_STRUCTURE_AND_NAMING.md](../docs/PROJECT_STRUCTURE_AND_NAMING.md) — packages, layouts, view IDs
- [docs/GIT_WORKFLOW.md](../docs/GIT_WORKFLOW.md) — branches, commits, pull requests

## Android foundation

The Gradle project uses Java 17, XML layouts, Jetpack Navigation, ViewBinding, Retrofit/OkHttp, and Room. The main shell has five top-level destinations: Explore, Map, Camera, Album, and Profile. Bottom navigation is rendered from `res/menu/bottom_nav_menu.xml` and `res/layout/item_bottom_nav.xml`.

`ExploreHomeFragment` is the reference MVVM flow: Fragment observes `ExploreViewModel`, which loads the Room-backed `DestinationRepository`; the repository fetches the REST resource and updates the cache. API paths and payload contracts must stay aligned with [`docs/API.md`](../docs/API.md). Nearby/arrival requests may carry exact coordinates, so HTTP logs must not include request bodies and must redact latitude/longitude query values.

## Explore flow (user-flow 1, no marking step)

`ExploreHomeFragment` (P06) → `SearchFragment` (P07) or `HeritageListFragment` (P08) → `HeritagePreviewFragment` (P10) → "Hỏi AI về di sản này" (`HistoricalRagChatFragment`, entry point only) or "Chỉ đường" (opens an installed map app at the heritage's public geofence centre via `util/MapIntents`; the app draws no route and never sends the user's position anywhere).

All four screens read the public catalogue (`GET /destinations`, `/destinations/{id}`, `/destinations/{id}/landmarks`). Pages are cached in Room, so search and the list still answer from the cache when the network fails. There is no button to mark a heritage as visited: arriving at a heritage starts the visit and unlocks it automatically (ADR 011, docs/API.md §7).

## Directions and automatic unlock (ADR 013)

"Chỉ đường" on the heritage preview (`ui/explore/DirectionsFlow`) explains and requests location (P44, then P44b for background location), arms **one** on-device geofence around the heritage for 3 hours (`location/GeofenceManager`, Play Services geofencing), and opens the external map app (`util/MapIntents`). The "Đang theo dõi để tự mở khóa…" banner with **Dừng theo dõi** shows on Explore home and on that heritage's preview.

When the geofence fires (`location/GeofenceBroadcastReceiver`), when the app opens, or when `LocationSimulator` plays a fake route, `location/ArrivalProcessor` runs `POST /destinations/{id}/arrival-checks` and, on `INSIDE`, `POST /visits` (with an `Idempotency-Key`). The geofence is then removed and "Đã mở khóa di sản" (P17, `ui/visit/UnlockedHeritageFragment`) opens, from a notification if the app was in the background. The geofence is also removed on **Dừng theo dõi** and on expiry.

Location privacy: device coordinates exist only as method arguments for one arrival check. They are never stored (the only persisted values are the heritage's public centre, radius and expiry), never logged, and never put in events or notifications. `LocationPrivacyTest` fails CI if the arrival code gains a `Log` call or a SharedPreferences/Room write.

Testing without walking: in a debug build, start tracking and tap **Giả lập đi tới nơi (debug)** on the banner. It plays a 12-step route that starts about 900 m south-west of the heritage and ends at its centre.

## CameraX capture, EXIF sanitization, and presigned upload (T25)

`CameraCaptureFragment` (P21) uses CameraX (`Preview`, `ImageCapture`, flash/lens/zoom controls) with runtime permission rationale (`PermissionRationaleHelper`). Captured JPEGs are stored under `files/pending_uploads/`, sanitized on-device via `ExifPrivacySanitizer` (removing GPS and device identifiers while preserving `TAG_ORIENTATION`) **before** SHA-256 hashing, enqueued in Room via `OfflineUploadQueueManager` (`POST /media/uploads` → unlogged presigned S3 `PUT` → `POST /media/uploads/{id}/complete`), and polled via `GET /photos/{id}` until `READY` so the signed thumbnail loads in Glide. Room observation (`PendingUploadDao.observeByVisit`) automatically recovers state after Fragment/app recreation, resumes polling when offline uploads drain on reconnect, refreshes expired thumbnail URLs on Glide load failure, and removes temporary files once terminal status is reached.

Local E2E verification with MinIO:
- **Android Emulator:** keep default `API_BASE_URL` (`http://10.0.2.2:8080/v1/`) and start backend with `S3_PUBLIC_PRESIGN_ENDPOINT=http://10.0.2.2:9000` so presigned PUT/GET URLs resolve from the emulator.
- **Physical device over USB:** run `adb reverse tcp:8080 tcp:8080` and `adb reverse tcp:9000 tcp:9000`, set `api.base.url=http://127.0.0.1:8080/v1/` in `android/local.properties`, and run backend with `S3_PUBLIC_PRESIGN_ENDPOINT=http://127.0.0.1:9000` (cleartext exceptions exist only in `src/debug/res/xml/network_security_config.xml`; release builds enforce HTTPS-only via `src/main/res/xml/network_security_config.xml`).


