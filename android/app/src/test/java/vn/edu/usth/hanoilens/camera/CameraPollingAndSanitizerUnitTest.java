package vn.edu.usth.hanoilens.camera;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import androidx.exifinterface.media.ExifInterface;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;
import vn.edu.usth.hanoilens.data.api.MediaApi;
import vn.edu.usth.hanoilens.data.local.PendingUploadDao;
import vn.edu.usth.hanoilens.data.local.PendingUploadEntity;
import vn.edu.usth.hanoilens.data.model.PhotoDto;
import vn.edu.usth.hanoilens.data.repository.CameraMediaRepository;
import vn.edu.usth.hanoilens.data.repository.OfflineUploadQueueManager;
import vn.edu.usth.hanoilens.util.ExifPrivacySanitizer;

/**
 * JVM unit tests for Task T25:
 * <ul>
 *   <li>{@link ExifPrivacySanitizer} strips GPS and device metadata while preserving {@code Orientation}.</li>
 *   <li>{@link CameraMediaRepository} sanitizes BEFORE SHA-256 hashing, uploads via presigned PUT,
 *       completes upload, and polls {@code GET /v1/photos/{photoId}} until {@code READY} or {@code FAILED}.</li>
 *   <li>{@link PhotoDto} extracts signed HTTP(S) thumbnail URLs and rejects raw {@code s3://} URIs.</li>
 *   <li>Static privacy check confirming T25 camera classes never log presigned URLs or GPS values.</li>
 * </ul>
 */
public class CameraPollingAndSanitizerUnitTest {

    @Rule
    public TemporaryFolder tempFolder = new TemporaryFolder();

    private ServerSocket serverSocket;
    private ExecutorService serverPool;
    private String baseUrl;
    private MediaApi mediaApi;
    private InMemoryPendingUploadDao dao;
    private OfflineUploadQueueManager queueManager;
    private CameraMediaRepository repository;

    private final AtomicInteger getPhotoCalls = new AtomicInteger(0);
    private final AtomicReference<String> declaredSha256 = new AtomicReference<>(null);
    private final AtomicReference<byte[]> uploadedBytes = new AtomicReference<>(null);
    private final AtomicReference<String> pollMode = new AtomicReference<>("READY_ON_THIRD");
    private final AtomicReference<String> createUploadMode = new AtomicReference<>("OK");
    private final AtomicReference<String> completeUploadMode = new AtomicReference<>("OK");
    private final java.util.concurrent.atomic.AtomicBoolean simulateOffline =
            new java.util.concurrent.atomic.AtomicBoolean(false);

    @Before
    public void setUp() throws Exception {
        getPhotoCalls.set(0);
        declaredSha256.set(null);
        uploadedBytes.set(null);
        pollMode.set("READY_ON_THIRD");
        createUploadMode.set("OK");
        completeUploadMode.set("OK");
        simulateOffline.set(false);

        serverSocket = new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"));
        int port = serverSocket.getLocalPort();
        baseUrl = "http://127.0.0.1:" + port + "/v1/";
        serverPool = Executors.newCachedThreadPool();
        serverPool.execute(this::acceptLoop);

        OkHttpClient client = new OkHttpClient.Builder()
                .addInterceptor(chain -> {
                    if (simulateOffline.get()) {
                        throw new IOException("Simulated offline network");
                    }
                    Request req = chain.request().newBuilder()
                            .header("Connection", "close")
                            .build();
                    return chain.proceed(req);
                })
                .build();

        Retrofit retrofit = new Retrofit.Builder()
                .baseUrl(baseUrl)
                .client(client)
                .addConverterFactory(GsonConverterFactory.create(new GsonBuilder().create()))
                .build();
        mediaApi = retrofit.create(MediaApi.class);
        dao = new InMemoryPendingUploadDao();
        queueManager = new OfflineUploadQueueManager(dao, mediaApi, client, Runnable::run);
        repository = new CameraMediaRepository(
                queueManager,
                dao,
                mediaApi,
                Executors.newSingleThreadExecutor(),
                ExifPrivacySanitizer::sanitize,
                millis -> { /* no real sleep in unit tests */ },
                0L,
                10,
                0L,
                10
        );
    }

    @After
    public void tearDown() throws Exception {
        if (repository != null) {
            repository.shutdown();
        }
        if (serverSocket != null && !serverSocket.isClosed()) {
            serverSocket.close();
        }
        if (serverPool != null) {
            serverPool.shutdownNow();
        }
    }

    @Test
    public void exifPrivacySanitizer_stripsGpsAndDeviceMetadataWhilePreservingOrientation() throws Exception {
        File jpeg = createJpegWithSensitiveExif("exif_sensitive.jpg");

        ExifInterface before = new ExifInterface(jpeg);
        assertNotNull("GPS latitude should be present before sanitization",
                before.getAttribute(ExifInterface.TAG_GPS_LATITUDE));
        assertEquals("Google", before.getAttribute(ExifInterface.TAG_MAKE));
        assertEquals("Pixel 8", before.getAttribute(ExifInterface.TAG_MODEL));
        assertEquals("SN-123456", before.getAttribute(ExifInterface.TAG_BODY_SERIAL_NUMBER));
        assertEquals(String.valueOf(ExifInterface.ORIENTATION_ROTATE_90),
                before.getAttribute(ExifInterface.TAG_ORIENTATION));

        ExifPrivacySanitizer.sanitize(jpeg);

        ExifInterface after = new ExifInterface(jpeg);
        assertNull(after.getAttribute(ExifInterface.TAG_GPS_LATITUDE));
        assertNull(after.getAttribute(ExifInterface.TAG_GPS_LATITUDE_REF));
        assertNull(after.getAttribute(ExifInterface.TAG_GPS_LONGITUDE));
        assertNull(after.getAttribute(ExifInterface.TAG_GPS_LONGITUDE_REF));
        assertNull(after.getAttribute(ExifInterface.TAG_GPS_ALTITUDE));
        assertNull(after.getAttribute(ExifInterface.TAG_GPS_ALTITUDE_REF));
        assertNull(after.getLatLong());
        assertNull(after.getAttribute(ExifInterface.TAG_MAKE));
        assertNull(after.getAttribute(ExifInterface.TAG_MODEL));
        assertNull(after.getAttribute(ExifInterface.TAG_BODY_SERIAL_NUMBER));
        assertNull(after.getAttribute(ExifInterface.TAG_USER_COMMENT));
        assertEquals(
                "Orientation must be preserved for upright rendering/server rotation",
                String.valueOf(ExifInterface.ORIENTATION_ROTATE_90),
                after.getAttribute(ExifInterface.TAG_ORIENTATION));
    }

    @Test
    public void exifPrivacySanitizer_stripsVendorTrailingBytesAfterJpegEoi() throws Exception {
        File jpeg = createJpegWithSensitiveExif("samsung_sef_trailer.jpg");
        // Append a synthetic Samsung SEF trailer after FF D9.
        byte[] original = Files.readAllBytes(jpeg.toPath());
        byte[] trailer = "SEFH\0\0\0\0SEFT".getBytes(StandardCharsets.US_ASCII);
        byte[] combined = new byte[original.length + trailer.length];
        System.arraycopy(original, 0, combined, 0, original.length);
        System.arraycopy(trailer, 0, combined, original.length, trailer.length);
        Files.write(jpeg.toPath(), combined);

        ExifPrivacySanitizer.sanitize(jpeg);

        byte[] cleaned = Files.readAllBytes(jpeg.toPath());
        assertTrue(cleaned.length >= 4);
        assertEquals((byte) 0xFF, cleaned[cleaned.length - 2]);
        assertEquals((byte) 0xD9, cleaned[cleaned.length - 1]);
    }

    @Test
    public void interruptedUpload_isResumedFromRoom() throws Exception {
        File jpeg = createJpegWithSensitiveExif("capture_interrupted.jpg");
        ExifPrivacySanitizer.sanitize(jpeg);
        simulateOffline.set(true);
        PendingUploadEntity item = queueManager.enqueuePhoto(
                jpeg, "vst_t25_01", "dst_van_mieu", "image/jpeg", null, "DESTINATION");
        item.setStatus(PendingUploadEntity.STATUS_UPLOADING);
        dao.update(item);

        simulateOffline.set(false);
        queueManager.drainQueueSync();

        PendingUploadEntity resumed = dao.findById(item.getLocalId());
        assertEquals(PendingUploadEntity.STATUS_PROCESSING, resumed.getStatus());
        assertNotNull(resumed.getRemotePhotoId());
    }

    @Test
    public void sanitizeUploadAndPoll_sanitizesBeforeHashingAndPollsUntilReadyThumbnail() throws Exception {
        File jpeg = createJpegWithSensitiveExif("capture_e2e.jpg");
        RecordingCallback callback = new RecordingCallback();

        repository.executeUploadAndPollSync(jpeg, "vst_t25_01", "dst_van_mieu", "DESTINATION", callback);

        assertTrue("onUploading must fire", callback.uploadingLocalId != null);
        assertEquals("pht_t25_01", callback.processingPhotoId);
        assertEquals("pht_t25_01", callback.readyPhotoId);
        assertNotNull(callback.readyThumbnailUrl);
        assertTrue(callback.readyThumbnailUrl.contains("/signed/thumb.jpg?X-Amz-Signature=t25sig"));
        assertNull(callback.errorCode);
        assertEquals("Poll should have retried twice while PROCESSING and completed on attempt 3",
                3, getPhotoCalls.get());

        // Verify Room record reached READY and temp cache file was cleaned up
        PendingUploadEntity stored = dao.findById(callback.uploadingLocalId);
        assertNotNull(stored);
        assertEquals(PendingUploadEntity.STATUS_READY, stored.getStatus());
        assertFalse("Temp cache file should be deleted after READY", jpeg.exists());

        // Verify bytes received by S3 PUT were sanitized BEFORE SHA-256 hashing
        byte[] putData = uploadedBytes.get();
        assertNotNull("S3 PUT must have received JPEG bytes", putData);
        String actualPutSha256 = Base64.getEncoder().encodeToString(
                MessageDigest.getInstance("SHA-256").digest(putData));
        assertEquals("Declared SHA-256 must match sanitized uploaded bytes",
                declaredSha256.get(), actualPutSha256);

        File receivedCopy = tempFolder.newFile("received_from_s3.jpg");
        try (FileOutputStream fos = new FileOutputStream(receivedCopy)) {
            fos.write(putData);
        }
        ExifInterface uploadedExif = new ExifInterface(receivedCopy);
        assertNull("Uploaded file must not contain GPS latitude",
                uploadedExif.getAttribute(ExifInterface.TAG_GPS_LATITUDE));
        assertNull("Uploaded file must not contain device Make",
                uploadedExif.getAttribute(ExifInterface.TAG_MAKE));
        assertEquals("Uploaded file must retain EXIF Orientation",
                String.valueOf(ExifInterface.ORIENTATION_ROTATE_90),
                uploadedExif.getAttribute(ExifInterface.TAG_ORIENTATION));
    }

    @Test
    public void pollPhotoUntilReady_stopsImmediatelyAndReportsErrorWhenServerMarksFailed() {
        pollMode.set("FAILED");
        RecordingCallback callback = new RecordingCallback();

        repository.pollPhotoUntilReadySync("pht_failed_01", null, null, callback);

        assertEquals(1, getPhotoCalls.get());
        assertNull(callback.readyThumbnailUrl);
        assertEquals("UNSUPPORTED_MEDIA_TYPE", callback.errorCode);
    }

    @Test
    public void pollPhotoUntilReady_deletesTempFileOnTerminalNotFound() throws Exception {
        pollMode.set("NOT_FOUND");
        File pendingFile = tempFolder.newFile("pending_404.jpg");
        assertTrue(pendingFile.exists());
        RecordingCallback callback = new RecordingCallback();

        repository.pollPhotoUntilReadySync("pht_missing_01", null, pendingFile, callback);

        assertEquals(1, getPhotoCalls.get());
        assertEquals(CameraMediaRepository.ERROR_PROCESSING_FAILED, callback.errorCode);
        assertFalse("Temp upload file must be deleted on terminal 404/401/403", pendingFile.exists());
    }

    @Test
    public void terminalCreateUpload422_marksFailedWithoutRequeueing() throws Exception {
        createUploadMode.set("PRECISION_ESCALATION_422");
        File jpeg = createJpegWithSensitiveExif("capture_422.jpg");
        RecordingCallback callback = new RecordingCallback();

        repository.executeUploadAndPollSync(jpeg, "vst_t25_01", "dst_van_mieu", "EXACT", callback);

        assertEquals("PRECISION_ESCALATION", callback.errorCode);
        assertNull(callback.queuedOfflineLocalId);
        PendingUploadEntity stored = dao.onlyEntity();
        assertNotNull(stored);
        assertEquals(PendingUploadEntity.STATUS_FAILED, stored.getStatus());
        assertEquals("PRECISION_ESCALATION", stored.getErrorCode());
        assertEquals("Terminal 4xx must not increment retryCount/requeue", 0, stored.getRetryCount());
        assertFalse("Local file must be cleaned up on terminal failure", jpeg.exists());
    }

    @Test
    public void completeUploadMissingPhotoId_marksFailedAndNeverStartsPolling() throws Exception {
        completeUploadMode.set("MISSING_ID");
        File jpeg = createJpegWithSensitiveExif("capture_missing_id.jpg");
        RecordingCallback callback = new RecordingCallback();

        repository.executeUploadAndPollSync(jpeg, "vst_t25_01", "dst_van_mieu", "DESTINATION", callback);

        assertEquals(OfflineUploadQueueManager.ERROR_INVALID_PHOTO_RESPONSE, callback.errorCode);
        assertEquals("Polling must never run when photoId is missing", 0, getPhotoCalls.get());
        PendingUploadEntity stored = dao.onlyEntity();
        assertNotNull(stored);
        assertEquals(PendingUploadEntity.STATUS_FAILED, stored.getStatus());
        assertFalse("Local file must be cleaned up when complete returns invalid photoId", jpeg.exists());
    }

    @Test
    public void timeoutThenResumedPoll_keepsRoomLinkageAndDeletesLocalFileWhenReady() throws Exception {
        pollMode.set("ALWAYS_PROCESSING");
        CameraMediaRepository shortTimeoutRepo = new CameraMediaRepository(
                queueManager, dao, mediaApi, Executors.newSingleThreadExecutor(),
                ExifPrivacySanitizer::sanitize, millis -> {}, 0L, 10, 0L, 2);

        File jpeg = createJpegWithSensitiveExif("capture_timeout.jpg");
        RecordingCallback firstRun = new RecordingCallback();
        shortTimeoutRepo.executeUploadAndPollSync(jpeg, "vst_t25_01", "dst_van_mieu", "DESTINATION", firstRun);

        assertEquals("pht_t25_01", firstRun.timeoutPhotoId);
        assertNull(firstRun.readyThumbnailUrl);
        assertTrue("Local file must remain until processing reaches a terminal state", jpeg.exists());
        PendingUploadEntity afterTimeout = dao.findById(firstRun.uploadingLocalId);
        assertNotNull(afterTimeout);
        assertEquals(PendingUploadEntity.STATUS_PROCESSING, afterTimeout.getStatus());
        assertEquals("pht_t25_01", afterTimeout.getRemotePhotoId());

        // Resume polling later (simulating user tap or Fragment recreation: tempFile arg is null, resolved via localId)
        pollMode.set("READY_IMMEDIATELY");
        RecordingCallback resumedRun = new RecordingCallback();
        shortTimeoutRepo.pollPhotoUntilReadySync("pht_t25_01", firstRun.uploadingLocalId, null, resumedRun);

        assertEquals("pht_t25_01", resumedRun.readyPhotoId);
        assertNotNull(resumedRun.readyThumbnailUrl);
        PendingUploadEntity afterResume = dao.findById(firstRun.uploadingLocalId);
        assertNotNull(afterResume);
        assertEquals(PendingUploadEntity.STATUS_READY, afterResume.getStatus());
        assertFalse("Resumed poll must delete local file resolved from Room upon READY", jpeg.exists());
        shortTimeoutRepo.shutdown();
    }

    @Test
    public void offlineCapture_recoversOnReconnectAndResumesPollingToReady() throws Exception {
        simulateOffline.set(true);
        File jpeg = createJpegWithSensitiveExif("capture_offline.jpg");
        RecordingCallback offlineCb = new RecordingCallback();

        repository.executeUploadAndPollSync(jpeg, "vst_t25_01", "dst_van_mieu", "DESTINATION", offlineCb);

        assertNotNull("Offline capture must report queuedOffline", offlineCb.queuedOfflineLocalId);
        assertTrue("Offline queued file must remain on disk until uploaded", jpeg.exists());
        PendingUploadEntity queued = dao.findById(offlineCb.queuedOfflineLocalId);
        assertNotNull(queued);
        assertEquals(PendingUploadEntity.STATUS_QUEUED, queued.getStatus());

        // Network returns -> OfflineUploadQueueManager drains queue -> Room row becomes PROCESSING with remotePhotoId
        simulateOffline.set(false);
        pollMode.set("READY_IMMEDIATELY");
        queueManager.drainQueueSync();

        PendingUploadEntity uploaded = dao.findById(offlineCb.queuedOfflineLocalId);
        assertNotNull(uploaded);
        assertEquals(PendingUploadEntity.STATUS_PROCESSING, uploaded.getStatus());
        assertEquals("pht_t25_01", uploaded.getRemotePhotoId());

        // Camera screen observes Room update and resumes polling automatically
        RecordingCallback resumedCb = new RecordingCallback();
        repository.pollPhotoUntilReadySync(
                uploaded.getRemotePhotoId(), uploaded.getLocalId(), null, resumedCb);

        assertEquals("pht_t25_01", resumedCb.readyPhotoId);
        assertNotNull(resumedCb.readyThumbnailUrl);
        assertEquals(PendingUploadEntity.STATUS_READY, dao.findById(uploaded.getLocalId()).getStatus());
        assertFalse("Local file must be cleaned up after offline upload finishes READY", jpeg.exists());
    }

    @Test
    public void fetchFreshThumbnail_returnsNewSignedUrlAndCleansUpLocalFile() throws Exception {
        pollMode.set("READY_IMMEDIATELY");
        File leftoverFile = tempFolder.newFile("leftover_ready.jpg");
        PendingUploadEntity readyEntity = new PendingUploadEntity(
                "local-ready-1", leftoverFile.getAbsolutePath(), leftoverFile.getName(),
                "vst_t25_01", "dst_van_mieu", "image/jpeg", 100L, "sha", "2026-12-19T00:00:00Z",
                "DESTINATION", "idem-1", "upl-1", "pht_t25_01",
                PendingUploadEntity.STATUS_READY, null, 0, 1L, 1L);
        dao.upsert(readyEntity);

        AtomicReference<String> refreshedUrl = new AtomicReference<>(null);
        AtomicReference<String> refreshErr = new AtomicReference<>(null);
        repository.fetchFreshThumbnailSync("pht_t25_01", "local-ready-1",
                new CameraMediaRepository.ThumbnailRefreshCallback() {
                    @Override
                    public void onThumbnailRefreshed(String photoId, String thumbnailUrl) {
                        refreshedUrl.set(thumbnailUrl);
                    }

                    @Override
                    public void onStillProcessing(String photoId) {
                    }

                    @Override
                    public void onRefreshFailed(String errorCode) {
                        refreshErr.set(errorCode);
                    }
                });

        assertNull(refreshErr.get());
        assertNotNull(refreshedUrl.get());
        assertTrue(refreshedUrl.get().contains("/signed/thumb.jpg?X-Amz-Signature=t25sig"));
        assertFalse("Leftover local file should be cleaned up on thumbnail refresh", leftoverFile.exists());
    }

    @Test
    public void releaseNetworkSecurityConfig_enforcesHttpsOnlyWithoutCleartextDomains() throws Exception {
        Path mainConfig = resolveAppPath("src/main/res/xml/network_security_config.xml");
        String xml = new String(Files.readAllBytes(mainConfig), StandardCharsets.UTF_8);
        assertTrue("Main network_security_config must enforce cleartextTrafficPermitted=\"false\"",
                xml.contains("cleartextTrafficPermitted=\"false\""));
        assertFalse("Main network_security_config must not allow cleartext traffic",
                xml.contains("cleartextTrafficPermitted=\"true\""));
        assertFalse("Main network_security_config must not whitelist localhost/loopback",
                xml.contains("127.0.0.1") || xml.contains("localhost") || xml.contains("10.0.2.2"));
    }

    @Test
    public void photoDto_resolveThumbnailUrl_rejectsRawS3UriAndPrefersThumbnailVariant() {
        JsonObject rawOnly = new JsonObject();
        rawOnly.addProperty("id", "pht_raw");
        rawOnly.addProperty("status", "READY");
        rawOnly.addProperty("thumbnailAssetUrl", "s3://hanoilens-media/photos/u/derived/p/thumb.jpg");
        assertNull(PhotoDto.fromJson(rawOnly).resolveThumbnailUrl());

        JsonObject withVariants = new JsonObject();
        withVariants.addProperty("id", "pht_signed");
        withVariants.addProperty("status", "READY");
        withVariants.addProperty("thumbnailAssetUrl", "https://storage.example/fallback-thumb");
        JsonArray variants = new JsonArray();
        JsonObject preview = new JsonObject();
        preview.addProperty("id", "v1");
        preview.addProperty("kind", "PREVIEW");
        preview.addProperty("status", "READY");
        preview.addProperty("url", "https://storage.example/preview?X-Amz-Signature=1");
        variants.add(preview);
        JsonObject thumb = new JsonObject();
        thumb.addProperty("id", "v2");
        thumb.addProperty("kind", "THUMBNAIL");
        thumb.addProperty("status", "READY");
        thumb.addProperty("url", "https://storage.example/thumb?X-Amz-Signature=2");
        variants.add(thumb);
        withVariants.add("variants", variants);

        PhotoDto parsed = PhotoDto.fromJson(withVariants);
        assertNotNull(parsed);
        assertEquals("https://storage.example/thumb?X-Amz-Signature=2", parsed.resolveThumbnailUrl());
        assertEquals("https://storage.example/preview?X-Amz-Signature=1", parsed.resolvePreviewUrl());
    }

    @Test
    public void cameraClasses_neverLogPresignedUrlsOrUseAndroidLog() throws Exception {
        String[] files = {
                "src/main/java/vn/edu/usth/hanoilens/util/ExifPrivacySanitizer.java",
                "src/main/java/vn/edu/usth/hanoilens/data/repository/CameraMediaRepository.java",
                "src/main/java/vn/edu/usth/hanoilens/viewmodel/CameraCaptureViewModel.java",
                "src/main/java/vn/edu/usth/hanoilens/ui/camera/CameraCaptureFragment.java"
        };
        for (String relPath : files) {
            Path p = resolveAppPath(relPath);
            String src = new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
            assertFalse(relPath + " must not import android.util.Log", src.contains("android.util.Log"));
            assertFalse(relPath + " must not call Log.d/Log.e/Log.i", src.contains("Log.d(") || src.contains("Log.e("));
        }
    }

    /** Minimal valid 1x1 baseline JPEG (SOI + APP0 JFIF + DQT + SOF0 + DHT + SOS + EOI). */
    private static final String MINIMAL_VALID_JPEG_BASE64 =
            "/9j/4AAQSkZJRgABAQAAAQABAAD/2wBDAAgGBgcGBQgHBwcJCQgKDBQNDAsLDBkSEw8UHRofHh0aHBwgJC4nICIsIxwcKDcpLDAxNDQ0Hyc5PTgyPC4zNDL/"
            + "wAALCAABAAEBAREA/8QAFAABAAAAAAAAAAAAAAAAAAAACf/EABQQAQAAAAAAAAAAAAAAAAAAAAD/2gAIAQEAAD8AVN//2Q==";

    /**
     * Builds a real binary JPEG containing an APP1 Exif/TIFF block with:
     * IFD0: Make="Google", Model="Pixel 8", Orientation=6, ExifIFD, GPSIFD;
     * ExifIFD: UserComment="sensitive comment", BodySerialNumber="SN-123456";
     * GPSIFD: GPSLatitudeRef="N", GPSLatitude=21°1'42.64", GPSLongitudeRef="E",
     *         GPSLongitude=105°50'7.93", GPSAltitudeRef=0, GPSAltitude=12/1.
     */
    private File createJpegWithSensitiveExif(String fileName) throws Exception {
        byte[] baseJpeg = Base64.getDecoder().decode(MINIMAL_VALID_JPEG_BASE64);
        byte[] tiff = buildSensitiveTiffPayload();

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        // SOI
        out.write(0xFF);
        out.write(0xD8);
        // APP1 Exif segment
        byte[] exifHeader = new byte[] {'E', 'x', 'i', 'f', 0x00, 0x00};
        int segmentLen = 2 + exifHeader.length + tiff.length;
        out.write(0xFF);
        out.write(0xE1);
        out.write((segmentLen >> 8) & 0xFF);
        out.write(segmentLen & 0xFF);
        out.write(exifHeader);
        out.write(tiff);
        // Remainder of JPEG after SOI
        out.write(baseJpeg, 2, baseJpeg.length - 2);

        File file = tempFolder.newFile(fileName);
        try (FileOutputStream fos = new FileOutputStream(file)) {
            fos.write(out.toByteArray());
        }
        return file;
    }

    private static byte[] buildSensitiveTiffPayload() throws IOException {
        // Big-endian TIFF ("MM", 0x002A, offset to IFD0 = 8)
        // IFD0 has 5 entries: 0x010F Make, 0x0110 Model, 0x0112 Orientation, 0x8769 ExifIFD, 0x8825 GPSIFD
        // ExifIFD has 2 entries: 0x9286 UserComment, 0xA431 BodySerialNumber
        // GPSIFD has 6 entries: 0x0001 LatRef, 0x0002 Lat, 0x0003 LonRef, 0x0004 Lon, 0x0005 AltRef, 0x0006 Alt
        int ifd0Offset = 8;
        int ifd0Size = 2 + 5 * 12 + 4; // 66
        int makeOffset = ifd0Offset + ifd0Size; // 74
        byte[] makeBytes = "Google\0".getBytes(StandardCharsets.US_ASCII); // 7
        int modelOffset = makeOffset + makeBytes.length; // 81
        byte[] modelBytes = "Pixel 8\0".getBytes(StandardCharsets.US_ASCII); // 8
        int exifIfdOffset = (modelOffset + modelBytes.length + 1) & ~1; // align even (90)
        int exifIfdSize = 2 + 2 * 12 + 4; // 30
        int userCommentOffset = exifIfdOffset + exifIfdSize; // 120
        byte[] userCommentBytes = "ASCII\0\0\0sensitive comment".getBytes(StandardCharsets.US_ASCII); // 25
        int serialOffset = userCommentOffset + userCommentBytes.length; // 145
        byte[] serialBytes = "SN-123456\0".getBytes(StandardCharsets.US_ASCII); // 10
        int gpsIfdOffset = (serialOffset + serialBytes.length + 1) & ~1; // align even (156)
        int gpsIfdSize = 2 + 6 * 12 + 4; // 78
        int latOffset = gpsIfdOffset + gpsIfdSize; // 234 (3 rationals = 24 bytes)
        int lonOffset = latOffset + 24; // 258 (3 rationals = 24 bytes)
        int altOffset = lonOffset + 24; // 282 (1 rational = 8 bytes)
        int totalLen = altOffset + 8; // 290

        byte[] buf = new byte[totalLen];
        // TIFF header
        buf[0] = 'M';
        buf[1] = 'M';
        putU16(buf, 2, 0x002A);
        putU32(buf, 4, ifd0Offset);

        // IFD0
        int p = ifd0Offset;
        putU16(buf, p, 5); p += 2;
        p = putIfdEntry(buf, p, 0x010F, 2, makeBytes.length, makeOffset); // Make
        p = putIfdEntry(buf, p, 0x0110, 2, modelBytes.length, modelOffset); // Model
        p = putIfdEntryShort(buf, p, 0x0112, ExifInterface.ORIENTATION_ROTATE_90); // Orientation = 6
        p = putIfdEntry(buf, p, 0x8769, 4, 1, exifIfdOffset); // ExifIFD
        p = putIfdEntry(buf, p, 0x8825, 4, 1, gpsIfdOffset); // GPSIFD
        putU32(buf, p, 0); // next IFD

        System.arraycopy(makeBytes, 0, buf, makeOffset, makeBytes.length);
        System.arraycopy(modelBytes, 0, buf, modelOffset, modelBytes.length);

        // ExifIFD
        p = exifIfdOffset;
        putU16(buf, p, 2); p += 2;
        p = putIfdEntry(buf, p, 0x9286, 7, userCommentBytes.length, userCommentOffset); // UserComment
        p = putIfdEntry(buf, p, 0xA431, 2, serialBytes.length, serialOffset); // BodySerialNumber
        putU32(buf, p, 0);

        System.arraycopy(userCommentBytes, 0, buf, userCommentOffset, userCommentBytes.length);
        System.arraycopy(serialBytes, 0, buf, serialOffset, serialBytes.length);

        // GPSIFD
        p = gpsIfdOffset;
        putU16(buf, p, 6); p += 2;
        p = putIfdEntryInlineAscii(buf, p, 0x0001, 'N'); // GPSLatitudeRef
        p = putIfdEntry(buf, p, 0x0002, 5, 3, latOffset); // GPSLatitude
        p = putIfdEntryInlineAscii(buf, p, 0x0003, 'E'); // GPSLongitudeRef
        p = putIfdEntry(buf, p, 0x0004, 5, 3, lonOffset); // GPSLongitude
        p = putIfdEntryInlineByte(buf, p, 0x0005, 0); // GPSAltitudeRef (above sea level)
        p = putIfdEntry(buf, p, 0x0006, 5, 1, altOffset); // GPSAltitude
        putU32(buf, p, 0);

        // GPSLatitude: 21/1, 1/1, 4264/100
        putRational(buf, latOffset, 21, 1);
        putRational(buf, latOffset + 8, 1, 1);
        putRational(buf, latOffset + 16, 4264, 100);
        // GPSLongitude: 105/1, 50/1, 793/100
        putRational(buf, lonOffset, 105, 1);
        putRational(buf, lonOffset + 8, 50, 1);
        putRational(buf, lonOffset + 16, 793, 100);
        // GPSAltitude: 12/1
        putRational(buf, altOffset, 12, 1);

        return buf;
    }

    private static int putIfdEntry(byte[] buf, int offset, int tag, int type, int count, int valueOrOffset) {
        putU16(buf, offset, tag);
        putU16(buf, offset + 2, type);
        putU32(buf, offset + 4, count);
        putU32(buf, offset + 8, valueOrOffset);
        return offset + 12;
    }

    private static int putIfdEntryShort(byte[] buf, int offset, int tag, int shortValue) {
        putU16(buf, offset, tag);
        putU16(buf, offset + 2, 3); // SHORT
        putU32(buf, offset + 4, 1);
        putU16(buf, offset + 8, shortValue);
        putU16(buf, offset + 10, 0);
        return offset + 12;
    }

    private static int putIfdEntryInlineAscii(byte[] buf, int offset, int tag, char ch) {
        putU16(buf, offset, tag);
        putU16(buf, offset + 2, 2); // ASCII
        putU32(buf, offset + 4, 2);
        buf[offset + 8] = (byte) ch;
        buf[offset + 9] = 0;
        return offset + 12;
    }

    private static int putIfdEntryInlineByte(byte[] buf, int offset, int tag, int byteVal) {
        putU16(buf, offset, tag);
        putU16(buf, offset + 2, 1); // BYTE
        putU32(buf, offset + 4, 1);
        buf[offset + 8] = (byte) byteVal;
        return offset + 12;
    }

    private static void putRational(byte[] buf, int offset, int num, int den) {
        putU32(buf, offset, num);
        putU32(buf, offset + 4, den);
    }

    private static void putU16(byte[] buf, int offset, int val) {
        buf[offset] = (byte) ((val >> 8) & 0xFF);
        buf[offset + 1] = (byte) (val & 0xFF);
    }

    private static void putU32(byte[] buf, int offset, int val) {
        buf[offset] = (byte) ((val >> 24) & 0xFF);
        buf[offset + 1] = (byte) ((val >> 16) & 0xFF);
        buf[offset + 2] = (byte) ((val >> 8) & 0xFF);
        buf[offset + 3] = (byte) (val & 0xFF);
    }

    private Path resolveAppPath(String relativeFromApp) {
        Path direct = Paths.get(relativeFromApp);
        if (Files.exists(direct)) {
            return direct;
        }
        return Paths.get("app", relativeFromApp);
    }

    private void acceptLoop() {
        while (!serverSocket.isClosed()) {
            try {
                Socket socket = serverSocket.accept();
                serverPool.execute(() -> handleClient(socket));
            } catch (IOException ignored) {
                return;
            }
        }
    }

    private void handleClient(Socket socket) {
        try (Socket s = socket) {
            s.setSoTimeout(3000);
            InputStream in = s.getInputStream();
            OutputStream out = s.getOutputStream();

            String requestLine = readLine(in);
            if (requestLine == null || requestLine.isEmpty()) {
                return;
            }
            String[] parts = requestLine.split(" ");
            String method = parts[0];
            String path = parts.length > 1 ? parts[1] : "/";

            int contentLength = 0;
            String headerLine;
            while ((headerLine = readLine(in)) != null && !headerLine.isEmpty()) {
                int idx = headerLine.indexOf(':');
                if (idx > 0) {
                    String name = headerLine.substring(0, idx).trim().toLowerCase(Locale.US);
                    String val = headerLine.substring(idx + 1).trim();
                    if ("content-length".equals(name)) {
                        contentLength = Integer.parseInt(val);
                    }
                }
            }
            byte[] bodyBytes = new byte[contentLength];
            int read = 0;
            while (read < contentLength) {
                int r = in.read(bodyBytes, read, contentLength - read);
                if (r < 0) break;
                read += r;
            }

            if ("POST".equals(method) && "/v1/media/uploads".equals(path)) {
                if ("PRECISION_ESCALATION_422".equals(createUploadMode.get())) {
                    writeHttp(out, 422, "{\"error\":{\"code\":\"PRECISION_ESCALATION\",\"message\":\"Exceeds visit precision\"}}", null);
                    return;
                }
                JsonObject reqJson = JsonParser.parseString(new String(bodyBytes, StandardCharsets.UTF_8))
                        .getAsJsonObject();
                declaredSha256.set(reqJson.get("sha256").getAsString());
                String putUrl = "http://127.0.0.1:" + serverSocket.getLocalPort() + "/s3/put";
                String resp = "{\"data\":{\"uploadId\":\"upl_t25_01\",\"uploadUrl\":\"" + putUrl
                        + "\",\"method\":\"PUT\",\"requiredHeaders\":{\"Content-Type\":\"image/jpeg\"}}}";
                writeHttp(out, 201, resp, null);
                return;
            }

            if ("PUT".equals(method) && "/s3/put".equals(path)) {
                uploadedBytes.set(bodyBytes);
                writeHttp(out, 200, "", "\"etag-t25\"");
                return;
            }

            if ("POST".equals(method) && path.endsWith("/complete")) {
                if ("MISSING_ID".equals(completeUploadMode.get())) {
                    writeHttp(out, 202, "{\"data\":{\"status\":\"PROCESSING\"}}", null);
                    return;
                }
                String resp = "{\"data\":{\"id\":\"pht_t25_01\",\"status\":\"PROCESSING\"}}";
                writeHttp(out, 202, resp, null);
                return;
            }

            if ("GET".equals(method) && path.startsWith("/v1/photos/")) {
                int callNum = getPhotoCalls.incrementAndGet();
                if ("NOT_FOUND".equals(pollMode.get())) {
                    writeHttp(out, 404, "{\"error\":{\"code\":\"NOT_FOUND\"}}", null);
                    return;
                }
                if ("FAILED".equals(pollMode.get())) {
                    String resp = "{\"data\":{\"id\":\"pht_failed_01\",\"status\":\"FAILED\","
                            + "\"errorCode\":\"UNSUPPORTED_MEDIA_TYPE\"}}";
                    writeHttp(out, 200, resp, null);
                    return;
                }
                if ("ALWAYS_PROCESSING".equals(pollMode.get())) {
                    String resp = "{\"data\":{\"id\":\"pht_t25_01\",\"status\":\"PROCESSING\"}}";
                    writeHttp(out, 200, resp, null);
                    return;
                }
                if (!"READY_IMMEDIATELY".equals(pollMode.get()) && callNum < 3) {
                    String resp = "{\"data\":{\"id\":\"pht_t25_01\",\"status\":\"PROCESSING\"}}";
                    writeHttp(out, 200, resp, null);
                    return;
                }
                String thumbUrl = "http://127.0.0.1:" + serverSocket.getLocalPort()
                        + "/signed/thumb.jpg?X-Amz-Signature=t25sig";
                String resp = "{\"data\":{\"id\":\"pht_t25_01\",\"status\":\"READY\","
                        + "\"variants\":[{\"id\":\"var_1\",\"kind\":\"THUMBNAIL\",\"status\":\"READY\","
                        + "\"url\":\"" + thumbUrl + "\"}]}}";
                writeHttp(out, 200, resp, null);
                return;
            }

            writeHttp(out, 404, "{\"error\":{\"code\":\"NOT_FOUND\"}}", null);
        } catch (IOException ignored) {
        }
    }

    private static String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        int prev = -1;
        int cur;
        while ((cur = in.read()) != -1) {
            if (cur == '\n') {
                byte[] arr = baos.toByteArray();
                int len = arr.length;
                if (len > 0 && prev == '\r') len--;
                return new String(arr, 0, len, StandardCharsets.UTF_8);
            }
            baos.write(cur);
            prev = cur;
        }
        return baos.size() == 0 ? null : baos.toString(StandardCharsets.UTF_8.name());
    }

    private static void writeHttp(OutputStream out, int code, String body, String etag) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        StringBuilder sb = new StringBuilder();
        sb.append("HTTP/1.1 ").append(code).append(" OK\r\n");
        sb.append("Content-Type: application/json\r\n");
        sb.append("Content-Length: ").append(bytes.length).append("\r\n");
        if (etag != null) {
            sb.append("ETag: ").append(etag).append("\r\n");
        }
        sb.append("Connection: close\r\n\r\n");
        out.write(sb.toString().getBytes(StandardCharsets.UTF_8));
        out.write(bytes);
        out.flush();
    }

    private static final class RecordingCallback implements CameraMediaRepository.UploadProgressCallback {
        String uploadingLocalId;
        String processingPhotoId;
        String readyPhotoId;
        String readyThumbnailUrl;
        String timeoutPhotoId;
        String queuedOfflineLocalId;
        String errorCode;

        @Override
        public void onUploading(String localId) {
            this.uploadingLocalId = localId;
        }

        @Override
        public void onProcessing(String photoId) {
            this.processingPhotoId = photoId;
        }

        @Override
        public void onReady(String photoId, String thumbnailUrl) {
            this.readyPhotoId = photoId;
            this.readyThumbnailUrl = thumbnailUrl;
        }

        @Override
        public void onProcessingTimeout(String photoId) {
            this.timeoutPhotoId = photoId;
        }

        @Override
        public void onQueuedOffline(String localId) {
            this.queuedOfflineLocalId = localId;
        }

        @Override
        public void onError(String errorCode) {
            this.errorCode = errorCode;
        }
    }

    private static final class InMemoryPendingUploadDao implements PendingUploadDao {
        private final Map<String, PendingUploadEntity> map = new LinkedHashMap<>();

        @Override
        public synchronized void upsert(PendingUploadEntity entity) {
            map.put(entity.getLocalId(), entity);
        }

        @Override
        public synchronized void update(PendingUploadEntity entity) {
            map.put(entity.getLocalId(), entity);
        }

        @Override
        public synchronized List<PendingUploadEntity> listResumableFifo() {
            List<PendingUploadEntity> out = new ArrayList<>();
            for (PendingUploadEntity e : map.values()) {
                if (PendingUploadEntity.STATUS_QUEUED.equals(e.getStatus())
                        || PendingUploadEntity.STATUS_UPLOADING.equals(e.getStatus())) {
                    out.add(e);
                }
            }
            out.sort(Comparator.comparingLong(PendingUploadEntity::getCreatedAtMs));
            return out;
        }

        @Override
        public synchronized PendingUploadEntity findById(String localId) {
            return map.get(localId);
        }

        synchronized PendingUploadEntity onlyEntity() {
            assertEquals(1, map.size());
            return map.values().iterator().next();
        }

        @Override
        public LiveData<List<PendingUploadEntity>> observeByVisit(String visitId) {
            return new MutableLiveData<>();
        }

        @Override
        public LiveData<List<PendingUploadEntity>> observeAll() {
            return new MutableLiveData<>();
        }

        @Override
        public synchronized void deleteById(String localId) {
            map.remove(localId);
        }

        @Override
        public synchronized void deleteCompleted() {
            map.values().removeIf(e -> PendingUploadEntity.STATUS_READY.equals(e.getStatus()));
        }
    }
}
