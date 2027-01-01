package vn.edu.usth.hanoilens.media;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.graphics.RectF;
import androidx.exifinterface.media.ExifInterface;
import com.google.gson.GsonBuilder;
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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import okhttp3.OkHttpClient;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;
import vn.edu.usth.hanoilens.data.api.MediaApi;
import vn.edu.usth.hanoilens.data.model.PhotoDto;
import vn.edu.usth.hanoilens.data.model.PhotoEditModels;
import vn.edu.usth.hanoilens.data.model.PhotoEditModels.AdjustmentsDto;
import vn.edu.usth.hanoilens.data.model.PhotoEditModels.CaptionLayerDto;
import vn.edu.usth.hanoilens.data.model.PhotoEditModels.CropDto;
import vn.edu.usth.hanoilens.data.model.PhotoEditModels.EditPresetsDto;
import vn.edu.usth.hanoilens.data.model.PhotoEditModels.ExportStatusDto;
import vn.edu.usth.hanoilens.data.model.PhotoEditModels.PhotoEditRequest;
import vn.edu.usth.hanoilens.data.model.PhotoEditModels.PhotoExportRequest;
import vn.edu.usth.hanoilens.data.model.PhotoEditModels.StickerEntryDto;
import vn.edu.usth.hanoilens.data.model.PhotoEditModels.StickerLayerDto;
import vn.edu.usth.hanoilens.data.repository.PhotoMediaRepository;
import vn.edu.usth.hanoilens.data.repository.PhotoMediaRepository.ApiError;
import vn.edu.usth.hanoilens.ui.journal.PhotoEditorCanvasView;
import vn.edu.usth.hanoilens.util.JourneyStampRenderer;
import vn.edu.usth.hanoilens.util.SafePhotoSaver;
import vn.edu.usth.hanoilens.viewmodel.PhotoEditViewModel;

/**
 * JVM unit tests for Task T56 (P34 Photo Viewer, P35 Photo Editor, P39 Journey Stamp Export):
 * <ul>
 *   <li>{@link PhotoDto} prioritizes latest {@code READY} {@code EDIT} variant and rejects {@code s3://}.</li>
 *   <li>{@link PhotoEditModels} caps {@code locationPrecision} without escalation and clamps DTO ranges.</li>
 *   <li>{@link PhotoMediaRepository} sends {@code Idempotency-Key}, polls edit/export with {@code 1->2->4->8s}
 *       backoff to {@code READY}, maps {@code 422 STICKER_NOT_AVAILABLE}, and downloads binaries without auth.</li>
 *   <li>{@link SafePhotoSaver} strips &amp; verifies zero EXIF GPS/device metadata while preserving orientation.</li>
 *   <li>Static privacy check confirming no T56 class calls {@code android.util.Log} with signed URLs or GPS.</li>
 * </ul>
 */
public class PhotoEditorExportUnitTest {

    @Rule
    public TemporaryFolder tempFolder = new TemporaryFolder();

    private ServerSocket serverSocket;
    private ExecutorService serverPool;
    private String baseUrl;
    private PhotoMediaRepository repository;

    private final List<Long> recordedBackoffDelays = Collections.synchronizedList(new ArrayList<>());
    private final AtomicInteger photoPollCalls = new AtomicInteger(0);
    private final AtomicInteger exportPollCalls = new AtomicInteger(0);
    private final AtomicReference<String> lastIdempotencyKey = new AtomicReference<>(null);
    private final AtomicReference<String> lastDownloadAuthHeader = new AtomicReference<>(null);
    private final AtomicReference<String> lastRequestBody = new AtomicReference<>(null);
    private final AtomicReference<String> editMode = new AtomicReference<>("OK");
    private final AtomicReference<String> exportMode = new AtomicReference<>("OK");
    private final byte[] fakeExportJpeg = createMinimalValidJpegBytes();

    @Before
    public void setUp() throws Exception {
        recordedBackoffDelays.clear();
        photoPollCalls.set(0);
        exportPollCalls.set(0);
        lastIdempotencyKey.set(null);
        lastDownloadAuthHeader.set(null);
        lastRequestBody.set(null);
        editMode.set("OK");
        exportMode.set("OK");

        serverSocket = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
        int port = serverSocket.getLocalPort();
        baseUrl = "http://127.0.0.1:" + port + "/v1/";

        serverPool = Executors.newCachedThreadPool();
        serverPool.submit(this::acceptLoop);

        Retrofit retrofit = new Retrofit.Builder()
                .baseUrl(baseUrl)
                .addConverterFactory(GsonConverterFactory.create(new GsonBuilder().create()))
                .build();
        MediaApi mediaApi = retrofit.create(MediaApi.class);
        repository = new PhotoMediaRepository(
                mediaApi,
                PhotoMediaRepository.buildUnloggedDownloadClient(),
                Executors.newSingleThreadExecutor(),
                recordedBackoffDelays::add,
                PhotoMediaRepository.DEFAULT_BACKOFF_MS,
                8);
    }

    @After
    public void tearDown() throws Exception {
        if (serverSocket != null && !serverSocket.isClosed()) {
            serverSocket.close();
        }
        if (serverPool != null) {
            serverPool.shutdownNow();
        }
    }

    @Test
    public void photoDto_prefersLatestReadyEditVariantAndExposesSourceVariantId() {
        String json = "{"
                + "\"id\":\"pht-1\","
                + "\"visitId\":\"vst-1\","
                + "\"destinationId\":\"dst-1\","
                + "\"status\":\"READY\","
                + "\"locationPrecision\":\"DISTRICT\","
                + "\"thumbnailAssetUrl\":\"s3://hanoilens-media/raw-thumb.jpg\","
                + "\"previewAssetUrl\":\"https://cdn.example/preview.jpg\","
                + "\"variants\":["
                + "{\"id\":\"v-thumb\",\"kind\":\"THUMBNAIL\",\"status\":\"READY\",\"url\":\"https://cdn.example/t.jpg\"},"
                + "{\"id\":\"v-prev\",\"kind\":\"PREVIEW\",\"status\":\"READY\",\"url\":\"https://cdn.example/p.jpg\"},"
                + "{\"id\":\"v-edit-1\",\"kind\":\"EDIT\",\"status\":\"READY\",\"url\":\"https://cdn.example/e1.jpg\"},"
                + "{\"id\":\"v-edit-2\",\"kind\":\"EDIT\",\"status\":\"READY\",\"url\":\"https://cdn.example/e2.jpg\"},"
                + "{\"id\":\"v-edit-3\",\"kind\":\"EDIT\",\"status\":\"PROCESSING\",\"url\":null}"
                + "]}";
        PhotoDto dto = PhotoDto.fromJson(JsonParser.parseString(json).getAsJsonObject());
        assertNotNull(dto);
        assertEquals("https://cdn.example/e2.jpg", dto.resolveDisplayUrl());
        assertEquals("v-edit-2", dto.resolveSourceVariantIdForExport());
        assertEquals("https://cdn.example/t.jpg", dto.resolveThumbnailUrl());
        assertEquals("dst-1", dto.getDestinationId());
    }

    @Test
    public void locationPrecision_enforcesCeilingWithoutEscalation() {
        assertEquals(
                Arrays.asList("NONE", "DISTRICT"),
                PhotoEditModels.allowedPrecisionsFor("DISTRICT"));
        assertEquals(
                Collections.singletonList("NONE"),
                PhotoEditModels.allowedPrecisionsFor("NONE"));
        assertTrue(PhotoEditModels.isPrecisionAllowed("DISTRICT", "DESTINATION"));
        assertTrue(PhotoEditModels.isPrecisionAllowed("NONE", "NONE"));
        assertFalse(PhotoEditModels.isPrecisionAllowed("DESTINATION", "DISTRICT"));
        assertFalse(PhotoEditModels.isPrecisionAllowed("EXACT", "DESTINATION"));
    }

    @Test
    public void canvasCoordinateMapping_roundTripsNormalizedCoordinatesWithinImageRect() {
        // 400x400 image fitted at (left=100, top=50) inside a letterboxed canvas view
        float[] center = PhotoEditorCanvasView.viewToNormalized(300f, 250f, 100f, 50f, 400f, 400f);
        assertEquals(0.5f, center[0], 0.001f);
        assertEquals(0.5f, center[1], 0.001f);

        // Out-of-bounds view coordinates clamp cleanly to [0..1]
        float[] clamped = PhotoEditorCanvasView.viewToNormalized(10f, 900f, 100f, 50f, 400f, 400f);
        assertEquals(0.0f, clamped[0], 0.001f);
        assertEquals(1.0f, clamped[1], 0.001f);

        float[] back = PhotoEditorCanvasView.normalizedToView(0.25f, 0.75f, 100f, 50f, 400f, 400f);
        assertEquals(200f, back[0], 0.001f);
        assertEquals(350f, back[1], 0.001f);
    }

    @Test
    public void photoEditSubmission_sendsIdempotencyKeyAndPollsWithBackoffToReady() {
        PhotoEditRequest req = new PhotoEditRequest(
                new CropDto(0.05, 0.05, 0.9, 0.9),
                -1.5,
                new AdjustmentsDto(0.2, -0.1, 0.1, 0.05),
                "HANOI_FILM",
                Collections.singletonList(new StickerLayerDto("stk_date", 0.8, 0.2, 1.0, 0.0, "07/11/2026")),
                Collections.singletonList(new CaptionLayerDto("Một sáng ở Văn Miếu", "fnt_handwriting_brush",
                        "#FFF8F1", 0.5, 0.8, 1.0, 0.0)));

        AtomicReference<String> submittedVariantId = new AtomicReference<>(null);
        AtomicReference<PhotoDto> readyPhoto = new AtomicReference<>(null);
        AtomicReference<ApiError> errorRef = new AtomicReference<>(null);

        repository.submitEditAndPollSync("pht-edit-1", req, "idem-edit-123",
                new PhotoMediaRepository.AsyncPollCallback<PhotoDto>() {
                    @Override
                    public void onSubmitted(String jobId) {
                        submittedVariantId.set(jobId);
                    }

                    @Override
                    public void onReady(PhotoDto result) {
                        readyPhoto.set(result);
                    }

                    @Override
                    public void onError(ApiError error) {
                        errorRef.set(error);
                    }
                });

        assertNull(errorRef.get());
        assertEquals("idem-edit-123", lastIdempotencyKey.get());
        assertEquals("var-edit-99", submittedVariantId.get());
        assertNotNull(readyPhoto.get());
        assertEquals("https://cdn.example/edited-ready.jpg", readyPhoto.get().resolveDisplayUrl());
        assertEquals(Arrays.asList(1000L, 2000L), recordedBackoffDelays);
    }

    @Test
    public void photoEditSubmission_mapsStickerNotAvailable422ToB6() {
        editMode.set("LOCKED_STICKER");
        PhotoEditRequest req = new PhotoEditRequest(
                null, null, null, null,
                Collections.singletonList(new StickerLayerDto("stk_stamp_locked", 0.5, 0.5, 1.0, 0.0, null)),
                null);

        AtomicReference<ApiError> errorRef = new AtomicReference<>(null);
        repository.submitEditAndPollSync("pht-edit-1", req, "idem-locked-1",
                new PhotoMediaRepository.AsyncPollCallback<PhotoDto>() {
                    @Override
                    public void onSubmitted(String jobId) {
                    }

                    @Override
                    public void onReady(PhotoDto result) {
                    }

                    @Override
                    public void onError(ApiError error) {
                        errorRef.set(error);
                    }
                });

        assertNotNull(errorRef.get());
        assertEquals(422, errorRef.get().httpCode);
        assertEquals(PhotoMediaRepository.CODE_STICKER_NOT_AVAILABLE, errorRef.get().code);
    }

    @Test
    public void photoExportSubmission_pollsToReadyAndDownloadsWithoutAuthHeader() throws Exception {
        PhotoExportRequest req = new PhotoExportRequest(
                "var-edit-99",
                PhotoEditModels.STYLE_POSTCARD,
                Arrays.asList(PhotoEditModels.FIELD_DESTINATION, PhotoEditModels.FIELD_CAPTURED_AT),
                PhotoEditModels.PRECISION_DISTRICT,
                90);

        AtomicReference<ExportStatusDto> readyExport = new AtomicReference<>(null);
        AtomicReference<ApiError> errorRef = new AtomicReference<>(null);
        repository.submitExportAndPollSync("pht-exp-1", req, "idem-exp-456",
                new PhotoMediaRepository.AsyncPollCallback<ExportStatusDto>() {
                    @Override
                    public void onSubmitted(String jobId) {
                    }

                    @Override
                    public void onReady(ExportStatusDto result) {
                        readyExport.set(result);
                    }

                    @Override
                    public void onError(ApiError error) {
                        errorRef.set(error);
                    }
                });

        assertNull(errorRef.get());
        assertEquals("idem-exp-456", lastIdempotencyKey.get());
        assertNotNull(readyExport.get());
        assertEquals(ExportStatusDto.STATUS_READY, readyExport.get().getStatus());
        assertNotNull(readyExport.get().getDownloadUrl());
        assertEquals(Arrays.asList(1000L, 2000L), recordedBackoffDelays);

        // Download exported JPEG using unlogged, unauthenticated client
        byte[] downloaded = repository.downloadBinarySync(readyExport.get().getDownloadUrl());
        assertArrayEquals(fakeExportJpeg, downloaded);
        assertNull("Presigned download must never send Authorization header", lastDownloadAuthHeader.get());
    }

    @Test
    public void safePhotoSaver_stripsAndVerifiesZeroGpsExifWhilePreservingOrientation() throws Exception {
        byte[] rawBytes = createJpegBytesWithSensitiveExif();
        File rawFile = tempFolder.newFile("with_gps.jpg");
        try (FileOutputStream fos = new FileOutputStream(rawFile)) {
            fos.write(rawBytes);
        }

        // Verify the binary EXIF fixture carries GPS coordinates, device identifiers, and orientation=6
        assertFalse("Fixture must start with GPS metadata", SafePhotoSaver.hasZeroGpsExif(rawFile));
        ExifInterface pre = new ExifInterface(rawFile);
        assertNotNull(pre.getAttribute(ExifInterface.TAG_GPS_LATITUDE));
        assertEquals("Google", pre.getAttribute(ExifInterface.TAG_MAKE));
        assertEquals("Pixel 8", pre.getAttribute(ExifInterface.TAG_MODEL));
        assertEquals("SN-PRIVATE-999", pre.getAttribute(ExifInterface.TAG_BODY_SERIAL_NUMBER));
        assertEquals(
                ExifInterface.ORIENTATION_ROTATE_90,
                pre.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL));

        File sanitizedDir = tempFolder.newFolder("sanitized");
        File clean = SafePhotoSaver.writeSanitizedFile(sanitizedDir, "export_clean.jpg", rawBytes);

        assertTrue("Sanitized file must contain zero GPS tags", SafePhotoSaver.hasZeroGpsExif(clean));
        ExifInterface post = new ExifInterface(clean);
        assertNull(post.getLatLong());
        assertNull(post.getAttribute(ExifInterface.TAG_GPS_LATITUDE));
        assertNull(post.getAttribute(ExifInterface.TAG_GPS_LONGITUDE));
        assertNull(post.getAttribute(ExifInterface.TAG_MAKE));
        assertNull(post.getAttribute(ExifInterface.TAG_MODEL));
        assertNull(post.getAttribute(ExifInterface.TAG_BODY_SERIAL_NUMBER));
        assertEquals(
                ExifInterface.ORIENTATION_ROTATE_90,
                post.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL));
    }

    @Test
    public void journeyStampPreview_respectsLocationPrecisionRedaction() {
        List<String> fields = Arrays.asList(PhotoEditModels.FIELD_DESTINATION, PhotoEditModels.FIELD_DISTRICT);
        assertEquals("", JourneyStampRenderer.formatPreviewLocation(
                PhotoEditModels.PRECISION_NONE, fields, "Văn Miếu - Quốc Tử Giám", "Đống Đa"));
        assertEquals("Đống Đa, Hà Nội", JourneyStampRenderer.formatPreviewLocation(
                PhotoEditModels.PRECISION_DISTRICT, fields, "Văn Miếu - Quốc Tử Giám", "Đống Đa"));
        assertEquals("Văn Miếu - Quốc Tử Giám, Đống Đa", JourneyStampRenderer.formatPreviewLocation(
                PhotoEditModels.PRECISION_DESTINATION, fields, "Văn Miếu - Quốc Tử Giám", "Đống Đa"));
    }

    @Test
    public void staticPrivacyAudit_noSignedUrlOrGpsLoggingInT56Classes() throws Exception {
        Path root = Paths.get("src/main/java/vn/edu/usth/hanoilens");
        String[] files = {
                "data/repository/PhotoMediaRepository.java",
                "util/SafePhotoSaver.java",
                "ui/journal/PhotoViewerFragment.java",
                "ui/journal/PhotoEditFragment.java",
                "ui/journal/PhotoExportFragment.java",
                "viewmodel/PhotoViewerViewModel.java",
                "viewmodel/PhotoEditViewModel.java",
                "viewmodel/PhotoExportViewModel.java"
        };
        for (String rel : files) {
            Path p = root.resolve(rel);
            assertTrue("Expected file to exist: " + rel, Files.exists(p));
            String source = new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
            assertFalse("T56 media/privacy class must not call android.util.Log: " + rel,
                    source.contains("android.util.Log") || source.contains("Log.d(")
                            || source.contains("Log.i(") || source.contains("Log.e(")
                            || source.contains("Log.w("));
        }
    }

    @Test
    public void repositorySharesDownloadClientAndPrunesStaleExportCache() throws Exception {
        OkHttpClient first = PhotoMediaRepository.getSharedUnloggedDownloadClient();
        OkHttpClient second = PhotoMediaRepository.getSharedUnloggedDownloadClient();
        assertTrue("Unlogged download OkHttpClient should be shared across ViewModels", first == second);

        AtomicInteger ran = new AtomicInteger(0);
        repository.submitBackground(ran::incrementAndGet).get();
        assertEquals(1, ran.get());

        File exportDir = tempFolder.newFolder("export_cache_prune");
        File stale = new File(exportDir, "old.jpg");
        File fresh = new File(exportDir, "new.jpg");
        assertTrue(stale.createNewFile());
        assertTrue(fresh.createNewFile());
        assertTrue(stale.setLastModified(System.currentTimeMillis() - 48L * 60L * 60L * 1000L));

        SafePhotoSaver.pruneStaleExportCache(exportDir, 24L * 60L * 60L * 1000L);
        assertFalse("Stale cached export should be pruned", stale.exists());
        assertTrue("Fresh cached export should remain", fresh.exists());
    }

    @Test
    public void editPolling_handlesFailedAndTimeoutStatesConsistently() {
        PhotoEditRequest req = new PhotoEditRequest(null, 90.0, null, "HANOI_FILM", null, null);

        // 1. FAILED variant state -> CODE_PROCESSING_FAILED
        editMode.set("POLL_FAILED");
        AtomicReference<ApiError> failedErr = new AtomicReference<>();
        repository.submitEditAndPollSync("pht-edit-1", req, "idem-fail-1",
                new PhotoMediaRepository.AsyncPollCallback<>() {
                    @Override public void onSubmitted(String jobId) {}
                    @Override public void onReady(PhotoDto result) {}
                    @Override public void onError(ApiError error) { failedErr.set(error); }
                });
        assertNotNull(failedErr.get());
        assertEquals(PhotoMediaRepository.CODE_PROCESSING_FAILED, failedErr.get().code);

        // 2. Stuck PROCESSING beyond maxPollAttempts -> CODE_POLL_TIMEOUT
        recordedBackoffDelays.clear();
        editMode.set("POLL_TIMEOUT");
        AtomicReference<ApiError> timeoutErr = new AtomicReference<>();
        repository.submitEditAndPollSync("pht-edit-1", req, "idem-timeout-1",
                new PhotoMediaRepository.AsyncPollCallback<>() {
                    @Override public void onSubmitted(String jobId) {}
                    @Override public void onReady(PhotoDto result) {}
                    @Override public void onError(ApiError error) { timeoutErr.set(error); }
                });
        assertNotNull(timeoutErr.get());
        assertEquals(PhotoMediaRepository.CODE_POLL_TIMEOUT, timeoutErr.get().code);
        assertEquals(7, recordedBackoffDelays.size());
    }

    @Test
    public void exportPolling_handlesFailedAndTimeoutStatesAndSendsSelectedSourceVariantId() {
        PhotoExportRequest req = new PhotoExportRequest(
                "var-edit-selected-42",
                PhotoEditModels.STYLE_HERITAGE_MONOGRAM,
                Arrays.asList(PhotoEditModels.FIELD_DESTINATION, PhotoEditModels.FIELD_CAPTURED_AT),
                PhotoEditModels.PRECISION_DESTINATION,
                90);

        // 1. FAILED export -> CODE_PROCESSING_FAILED and verify sourceVariantId in request JSON
        exportMode.set("POLL_FAILED");
        AtomicReference<ApiError> failedErr = new AtomicReference<>();
        repository.submitExportAndPollSync("pht-exp-1", req, "idem-exp-fail",
                new PhotoMediaRepository.AsyncPollCallback<>() {
                    @Override public void onSubmitted(String jobId) {}
                    @Override public void onReady(ExportStatusDto result) {}
                    @Override public void onError(ApiError error) { failedErr.set(error); }
                });
        assertNotNull(failedErr.get());
        assertEquals(PhotoMediaRepository.CODE_PROCESSING_FAILED, failedErr.get().code);
        assertNotNull(lastRequestBody.get());
        assertTrue("Export request must transmit selected sourceVariantId",
                lastRequestBody.get().contains("\"sourceVariantId\":\"var-edit-selected-42\""));

        // 2. Stuck PROCESSING -> CODE_POLL_TIMEOUT
        exportMode.set("POLL_TIMEOUT");
        AtomicReference<ApiError> timeoutErr = new AtomicReference<>();
        repository.submitExportAndPollSync("pht-exp-1", req, "idem-exp-timeout",
                new PhotoMediaRepository.AsyncPollCallback<>() {
                    @Override public void onSubmitted(String jobId) {}
                    @Override public void onReady(ExportStatusDto result) {}
                    @Override public void onError(ApiError error) { timeoutErr.set(error); }
                });
        assertNotNull(timeoutErr.get());
        assertEquals(PhotoMediaRepository.CODE_POLL_TIMEOUT, timeoutErr.get().code);
    }

    @Test
    public void catalogueParsing_matchesBackendStickersPresetsAndFontsContract() {
        AtomicReference<List<StickerEntryDto>> stickersRef = new AtomicReference<>();
        repository.getStickersSync(new PhotoMediaRepository.ResultCallback<>() {
            @Override public void onSuccess(List<StickerEntryDto> data) { stickersRef.set(data); }
            @Override public void onError(ApiError error) {}
        });
        assertNotNull(stickersRef.get());
        assertEquals(3, stickersRef.get().size());
        assertEquals("stk_postmark_hanoi", stickersRef.get().get(0).getId());
        assertTrue(stickersRef.get().get(0).isAvailable());
        assertFalse(stickersRef.get().get(0).isAllowsText());
        assertEquals("stk_date", stickersRef.get().get(1).getId());
        assertTrue(stickersRef.get().get(1).isAllowsText());
        assertEquals("stk_stamp_0001", stickersRef.get().get(2).getId());
        assertFalse(stickersRef.get().get(2).isAvailable());

        AtomicReference<EditPresetsDto> presetsRef = new AtomicReference<>();
        repository.getEditPresetsSync(new PhotoMediaRepository.ResultCallback<>() {
            @Override public void onSuccess(EditPresetsDto data) { presetsRef.set(data); }
            @Override public void onError(ApiError error) {}
        });
        assertNotNull(presetsRef.get());
        assertEquals(3, presetsRef.get().getColorPresets().size());
        assertEquals("HANOI_FILM", presetsRef.get().getColorPresets().get(0).getId());
        assertEquals(5, presetsRef.get().getCaptionFonts().size());
        assertEquals("fnt_handwriting_brush", presetsRef.get().getCaptionFonts().get(0).getId());
    }

    @Test
    public void photoDto_keepsCleanPreviewForReEditingWhileSelectingNewestEditForViewerAndExport() {
        String json = "{"
                + "\"id\":\"pht-2\","
                + "\"status\":\"READY\","
                + "\"variants\":["
                + "  {\"id\":\"v-prev\",\"kind\":\"PREVIEW\",\"status\":\"READY\",\"url\":\"https://cdn.example/orig-preview.jpg\"},"
                + "  {\"id\":\"v-edit-1\",\"kind\":\"EDIT\",\"status\":\"READY\",\"url\":\"https://cdn.example/edit-1.jpg\"},"
                + "  {\"id\":\"v-edit-2\",\"kind\":\"EDIT\",\"status\":\"READY\",\"url\":\"https://cdn.example/edit-2.jpg\"}"
                + "]}";
        PhotoDto dto = PhotoDto.fromJson(JsonParser.parseString(json).getAsJsonObject());
        assertNotNull(dto);
        assertEquals("https://cdn.example/orig-preview.jpg", dto.resolvePreviewUrl());
        assertEquals("https://cdn.example/edit-2.jpg", dto.resolveDisplayUrl());
        assertEquals("v-edit-2", dto.resolveSourceVariantIdForExport());
    }

    @Test
    public void rotatedCrop_computesTrueAspectAndMapsCleanlyToBackendUnrotatedSpace() {
        // Portrait 900x1200 photo rotated +90 deg becomes landscape 1200x900 (aspect 4:3)
        CropDto square = PhotoEditViewModel.computeCenteredCrop(900, 1200, 90f, 1f);
        assertEquals(0.75, square.width, 0.001);
        assertEquals(1.0, square.height, 0.001);
        assertEquals(0.125, square.x, 0.001);
        assertEquals(0.0, square.y, 0.001);

        CropDto fourByThree = PhotoEditViewModel.computeCenteredCrop(900, 1200, 90f, 4f / 3f);
        assertEquals(1.0, fourByThree.width, 0.001);
        assertEquals(1.0, fourByThree.height, 0.001);

        CropDto threeByFour = PhotoEditViewModel.computeCenteredCrop(900, 1200, 90f, 3f / 4f);
        // On 1200x900 canvas, 3:4 full-height crop is 675x900 -> width = 675/1200 = 0.5625, height = 1.0
        assertEquals(0.5625, threeByFour.width, 0.001);
        assertEquals(1.0, threeByFour.height, 0.001);

        // Verify EditState.toRequest() converts rotated crop into unrotated space for backend (crop-then-rotate)
        PhotoEditViewModel.EditState state = new PhotoEditViewModel.EditState(
                square, 90f, 0f, 0f, 0f, 0f, "", Collections.emptyList(), Collections.emptyList());
        PhotoEditRequest req = state.toRequest();
        assertNotNull(req.crop);
        // Unrotated 900x1200 cropped by (x=0, y=0.125, w=1.0, h=0.75) -> 900x900 square!
        assertEquals(0.0, req.crop.x, 0.001);
        assertEquals(0.125, req.crop.y, 0.001);
        assertEquals(1.0, req.crop.width, 0.001);
        assertEquals(0.75, req.crop.height, 0.001);

        // Round-trip through fromRequest() restores the exact UI crop
        PhotoEditViewModel.EditState restored = PhotoEditViewModel.EditState.fromRequest(req);
        assertNotNull(restored.crop);
        assertEquals(square.x, restored.crop.x, 0.001);
        assertEquals(square.y, restored.crop.y, 0.001);
        assertEquals(square.width, restored.crop.width, 0.001);
        assertEquals(square.height, restored.crop.height, 0.001);

        // Check crop ratio formatting pill helper
        assertEquals("1:1", PhotoEditorCanvasView.formatCropAspectLabel(1.01f));
        assertEquals("4:3", PhotoEditorCanvasView.formatCropAspectLabel(4f / 3f));
        assertEquals("3:4", PhotoEditorCanvasView.formatCropAspectLabel(3f / 4f));
    }

    @Test
    public void savedEditRecipe_roundTripsFullStateForLightroomStyleReEditing() {
        List<StickerLayerDto> stickers = Arrays.asList(
                new StickerLayerDto("stk_date", 0.25, 0.2, 1.2, -5.0, "01.01.2027"),
                new StickerLayerDto("stk_postmark_hanoi", 0.8, 0.25, 0.9, 12.0, null));
        List<CaptionLayerDto> captions = Collections.singletonList(
                new CaptionLayerDto("Chùa Một Cột", "fnt_handwriting_brush", "#A63A2A", 0.5, 0.82, 1.1, 0.0));
        CropDto uiCrop = new CropDto(0.1, 0.05, 0.8, 0.9);
        PhotoEditViewModel.EditState original = new PhotoEditViewModel.EditState(
                uiCrop, -90f, 0.25f, -0.15f, 0.30f, 0.20f, "SEPIA_1990", stickers, captions);

        String json = new GsonBuilder().create().toJson(original.toRequest());
        PhotoEditRequest deserialized = new GsonBuilder().create().fromJson(json, PhotoEditRequest.class);
        PhotoEditViewModel.EditState reloaded = PhotoEditViewModel.EditState.fromRequest(deserialized);

        assertEquals(-90f, reloaded.rotationDegrees, 0.01f);
        assertEquals("SEPIA_1990", reloaded.colorPreset);
        assertEquals(0.25f, reloaded.exposure, 0.01f);
        assertEquals(-0.15f, reloaded.highlights, 0.01f);
        assertEquals(0.30f, reloaded.shadows, 0.01f);
        assertEquals(0.20f, reloaded.temperature, 0.01f);
        assertNotNull(reloaded.crop);
        assertEquals(uiCrop.x, reloaded.crop.x, 0.001);
        assertEquals(uiCrop.y, reloaded.crop.y, 0.001);
        assertEquals(uiCrop.width, reloaded.crop.width, 0.001);
        assertEquals(uiCrop.height, reloaded.crop.height, 0.001);
        assertEquals(2, reloaded.stickers.size());
        assertEquals("01.01.2027", reloaded.stickers.get(0).text);
        assertEquals(1, reloaded.captions.size());
        assertEquals("Chùa Một Cột", reloaded.captions.get(0).text);
        assertEquals("fnt_handwriting_brush", reloaded.captions.get(0).fontId);
        assertEquals("#A63A2A", reloaded.captions.get(0).color);
    }

    // ---- Minimal local HTTP server ----

    private void acceptLoop() {
        while (!serverSocket.isClosed()) {
            try {
                Socket client = serverSocket.accept();
                serverPool.submit(() -> handleClient(client));
            } catch (IOException ignored) {
                break;
            }
        }
    }

    private void handleClient(Socket socket) {
        try (Socket s = socket;
             InputStream in = s.getInputStream();
             OutputStream out = s.getOutputStream()) {
            String requestHead = readHttpHeaders(in);
            if (requestHead.isEmpty()) return;
            String[] lines = requestHead.split("\r\n");
            String[] reqLine = lines[0].split(" ");
            String method = reqLine[0];
            String path = reqLine[1];

            int contentLength = 0;
            String auth = null;
            for (int i = 1; i < lines.length; i++) {
                int idx = lines[i].indexOf(':');
                if (idx <= 0) continue;
                String name = lines[i].substring(0, idx).trim().toLowerCase(Locale.ROOT);
                String val = lines[i].substring(idx + 1).trim();
                if ("content-length".equals(name)) {
                    contentLength = Integer.parseInt(val);
                } else if ("idempotency-key".equals(name)) {
                    lastIdempotencyKey.set(val);
                } else if ("authorization".equals(name)) {
                    auth = val;
                }
            }
            if (contentLength > 0) {
                byte[] bodyBytes = new byte[contentLength];
                int read = 0;
                while (read < contentLength) {
                    int n = in.read(bodyBytes, read, contentLength - read);
                    if (n == -1) break;
                    read += n;
                }
                lastRequestBody.set(new String(bodyBytes, 0, read, StandardCharsets.UTF_8));
            }

            if ("GET".equals(method) && path.endsWith("/stickers")) {
                writeJson(out, 200, "{\"data\":["
                        + "{\"id\":\"stk_postmark_hanoi\",\"type\":\"POSTMARK\",\"imageUrl\":\"http://localhost/media/stickers/stk_postmark_hanoi.png\",\"allowsText\":false,\"landmarkId\":null,\"available\":true},"
                        + "{\"id\":\"stk_date\",\"type\":\"DATE\",\"imageUrl\":\"http://localhost/media/stickers/stk_date.png\",\"allowsText\":true,\"landmarkId\":null,\"available\":true},"
                        + "{\"id\":\"stk_stamp_0001\",\"type\":\"STAMP\",\"imageUrl\":\"http://localhost/media/stickers/stk_stamp_template.png\",\"allowsText\":false,\"landmarkId\":\"00000000-0000-0000-0000-000000000001\",\"available\":false}"
                        + "]}");
                return;
            }
            if ("GET".equals(method) && path.endsWith("/edit-presets")) {
                writeJson(out, 200, "{\"data\":{\"colorPresets\":["
                        + "{\"id\":\"HANOI_FILM\",\"name\":\"Hanoi Film\",\"previewUrl\":\"http://localhost/media/presets/hanoi-film.jpg\"},"
                        + "{\"id\":\"SEPIA_1990\",\"name\":\"Sepia 1990\",\"previewUrl\":\"http://localhost/media/presets/sepia-1990.jpg\"},"
                        + "{\"id\":\"FADED_POSTCARD\",\"name\":\"Faded Postcard\",\"previewUrl\":\"http://localhost/media/presets/faded-postcard.jpg\"}"
                        + "],\"captionFonts\":["
                        + "{\"id\":\"fnt_handwriting_brush\",\"name\":\"Handwriting Brush\",\"previewUrl\":\"http://localhost/media/fonts/handwriting-brush.png\"},"
                        + "{\"id\":\"fnt_handwriting_pen\",\"name\":\"Handwriting Pen\",\"previewUrl\":\"http://localhost/media/fonts/handwriting-pen.png\"},"
                        + "{\"id\":\"fnt_sans_clean\",\"name\":\"Clean Sans\",\"previewUrl\":\"http://localhost/media/fonts/sans-clean.png\"},"
                        + "{\"id\":\"fnt_heritage_serif\",\"name\":\"Heritage Serif\",\"previewUrl\":\"http://localhost/media/fonts/heritage-serif.png\"},"
                        + "{\"id\":\"fnt_postmark_mono\",\"name\":\"Postmark Mono\",\"previewUrl\":\"http://localhost/media/fonts/postmark-mono.png\"}"
                        + "]}}");
                return;
            }
            if ("POST".equals(method) && path.endsWith("/edits")) {
                if ("LOCKED_STICKER".equals(editMode.get())) {
                    writeJson(out, 422, "{\"error\":{\"code\":\"STICKER_NOT_AVAILABLE\",\"message\":\"Locked\"}}");
                } else {
                    writeJson(out, 202, "{\"data\":{\"id\":\"var-edit-99\",\"kind\":\"EDIT\",\"status\":\"PENDING\"}}");
                }
                return;
            }
            if ("GET".equals(method) && path.contains("/v1/photos/")) {
                int call = photoPollCalls.incrementAndGet();
                String mode = editMode.get();
                String variantStatus;
                String variantUrl = "null";
                if ("POLL_FAILED".equals(mode)) {
                    variantStatus = "FAILED";
                } else if ("POLL_TIMEOUT".equals(mode)) {
                    variantStatus = "PROCESSING";
                } else {
                    variantStatus = call >= 3 ? "READY" : "PROCESSING";
                    if (call >= 3) {
                        variantUrl = "\"https://cdn.example/edited-ready.jpg\"";
                    }
                }
                writeJson(out, 200, "{\"data\":{\"id\":\"pht-edit-1\",\"status\":\"READY\",\"variants\":["
                        + "{\"id\":\"var-edit-99\",\"kind\":\"EDIT\",\"status\":\"" + variantStatus
                        + "\",\"url\":" + variantUrl + "}]}}");
                return;
            }
            if ("POST".equals(method) && path.endsWith("/exports")) {
                writeJson(out, 202, "{\"data\":{\"id\":\"exp-77\",\"status\":\"PENDING\",\"statusUrl\":\"/v1/exports/exp-77\"}}");
                return;
            }
            if ("GET".equals(method) && path.contains("/v1/exports/exp-77")) {
                int call = exportPollCalls.incrementAndGet();
                String mode = exportMode.get();
                if ("POLL_FAILED".equals(mode)) {
                    writeJson(out, 200, "{\"data\":{\"id\":\"exp-77\",\"status\":\"FAILED\"}}");
                } else if ("POLL_TIMEOUT".equals(mode)) {
                    writeJson(out, 200, "{\"data\":{\"id\":\"exp-77\",\"status\":\"PROCESSING\"}}");
                } else if (call >= 2) {
                    String dlUrl = baseUrl.replace("/v1/", "/signed/exp-77.jpg");
                    writeJson(out, 200, "{\"data\":{\"id\":\"exp-77\",\"status\":\"READY\","
                            + "\"downloadUrl\":\"" + dlUrl + "\",\"expiresAt\":\"2026-12-30T00:00:00Z\"}}");
                } else {
                    writeJson(out, 200, "{\"data\":{\"id\":\"exp-77\",\"status\":\"PROCESSING\"}}");
                }
                return;
            }
            if ("GET".equals(method) && path.startsWith("/signed/exp-77.jpg")) {
                lastDownloadAuthHeader.set(auth);
                String headers = "HTTP/1.1 200 OK\r\n"
                        + "Content-Type: image/jpeg\r\n"
                        + "Content-Length: " + fakeExportJpeg.length + "\r\n"
                        + "Connection: close\r\n\r\n";
                out.write(headers.getBytes(StandardCharsets.US_ASCII));
                out.write(fakeExportJpeg);
                out.flush();
                return;
            }
            writeJson(out, 404, "{\"error\":{\"code\":\"NOT_FOUND\",\"message\":\"Not found\"}}");
        } catch (Exception ignored) {
        }
    }

    private static String readHttpHeaders(InputStream in) throws IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        int prev1 = -1, prev2 = -1, prev3 = -1;
        int b;
        while ((b = in.read()) != -1) {
            buf.write(b);
            if (prev3 == '\r' && prev2 == '\n' && prev1 == '\r' && b == '\n') {
                break;
            }
            prev3 = prev2;
            prev2 = prev1;
            prev1 = b;
        }
        return buf.toString(StandardCharsets.UTF_8.name());
    }

    private static void writeJson(OutputStream out, int status, String json) throws IOException {
        byte[] body = json.getBytes(StandardCharsets.UTF_8);
        String headers = "HTTP/1.1 " + status + " OK\r\n"
                + "Content-Type: application/json\r\n"
                + "Content-Length: " + body.length + "\r\n"
                + "Connection: close\r\n\r\n";
        out.write(headers.getBytes(StandardCharsets.US_ASCII));
        out.write(body);
        out.flush();
    }

    /** Builds a valid 1x1 JPEG with a real APP1 TIFF EXIF block containing GPS, device info, and Orientation=6. */
    private static byte[] createJpegBytesWithSensitiveExif() throws IOException {
        byte[] baseJpeg = createMinimalValidJpegBytes();
        byte[] tiff = buildSensitiveTiffPayload();
        byte[] exifHeader = new byte[]{'E', 'x', 'i', 'f', 0x00, 0x00};
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(0xFF);
        out.write(0xD8);
        int segmentLen = 2 + exifHeader.length + tiff.length;
        out.write(0xFF);
        out.write(0xE1);
        out.write((segmentLen >> 8) & 0xFF);
        out.write(segmentLen & 0xFF);
        out.write(exifHeader);
        out.write(tiff);
        out.write(baseJpeg, 2, baseJpeg.length - 2);
        return out.toByteArray();
    }

    private static byte[] buildSensitiveTiffPayload() {
        int ifd0Offset = 8;
        int ifd0Size = 2 + 5 * 12 + 4;
        int makeOffset = ifd0Offset + ifd0Size;
        byte[] makeBytes = "Google\0".getBytes(StandardCharsets.US_ASCII);
        int modelOffset = makeOffset + makeBytes.length;
        byte[] modelBytes = "Pixel 8\0".getBytes(StandardCharsets.US_ASCII);
        int exifIfdOffset = (modelOffset + modelBytes.length + 1) & ~1;
        int exifIfdSize = 2 + 12 + 4;
        int serialOffset = exifIfdOffset + exifIfdSize;
        byte[] serialBytes = "SN-PRIVATE-999\0".getBytes(StandardCharsets.US_ASCII);
        int gpsIfdOffset = (serialOffset + serialBytes.length + 1) & ~1;
        int gpsIfdSize = 2 + 6 * 12 + 4;
        int latOffset = gpsIfdOffset + gpsIfdSize;
        int lonOffset = latOffset + 24;
        int altOffset = lonOffset + 24;
        int totalLen = altOffset + 8;

        byte[] buf = new byte[totalLen];
        buf[0] = 'M';
        buf[1] = 'M';
        putU16(buf, 2, 0x002A);
        putU32(buf, 4, ifd0Offset);

        int p = ifd0Offset;
        putU16(buf, p, 5); p += 2;
        p = putIfdEntry(buf, p, 0x010F, 2, makeBytes.length, makeOffset);
        p = putIfdEntry(buf, p, 0x0110, 2, modelBytes.length, modelOffset);
        p = putIfdEntryShort(buf, p, 0x0112, ExifInterface.ORIENTATION_ROTATE_90);
        p = putIfdEntry(buf, p, 0x8769, 4, 1, exifIfdOffset);
        p = putIfdEntry(buf, p, 0x8825, 4, 1, gpsIfdOffset);
        putU32(buf, p, 0);

        System.arraycopy(makeBytes, 0, buf, makeOffset, makeBytes.length);
        System.arraycopy(modelBytes, 0, buf, modelOffset, modelBytes.length);

        p = exifIfdOffset;
        putU16(buf, p, 1); p += 2;
        p = putIfdEntry(buf, p, 0xA431, 2, serialBytes.length, serialOffset);
        putU32(buf, p, 0);
        System.arraycopy(serialBytes, 0, buf, serialOffset, serialBytes.length);

        p = gpsIfdOffset;
        putU16(buf, p, 6); p += 2;
        p = putIfdEntryInlineAscii(buf, p, 0x0001, 'N');
        p = putIfdEntry(buf, p, 0x0002, 5, 3, latOffset);
        p = putIfdEntryInlineAscii(buf, p, 0x0003, 'E');
        p = putIfdEntry(buf, p, 0x0004, 5, 3, lonOffset);
        p = putIfdEntryInlineByte(buf, p, 0x0005, 0);
        p = putIfdEntry(buf, p, 0x0006, 5, 1, altOffset);
        putU32(buf, p, 0);

        putRational(buf, latOffset, 21, 1);
        putRational(buf, latOffset + 8, 1, 1);
        putRational(buf, latOffset + 16, 4260, 100);
        putRational(buf, lonOffset, 105, 1);
        putRational(buf, lonOffset + 8, 50, 1);
        putRational(buf, lonOffset + 16, 780, 100);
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
        putU16(buf, offset + 2, 3);
        putU32(buf, offset + 4, 1);
        putU16(buf, offset + 8, shortValue);
        putU16(buf, offset + 10, 0);
        return offset + 12;
    }

    private static int putIfdEntryInlineAscii(byte[] buf, int offset, int tag, char ch) {
        putU16(buf, offset, tag);
        putU16(buf, offset + 2, 2);
        putU32(buf, offset + 4, 2);
        buf[offset + 8] = (byte) ch;
        buf[offset + 9] = 0;
        return offset + 12;
    }

    private static int putIfdEntryInlineByte(byte[] buf, int offset, int tag, int byteVal) {
        putU16(buf, offset, tag);
        putU16(buf, offset + 2, 1);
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

    /** Minimal valid 1x1 baseline JPEG bytes recognized by AndroidX ExifInterface. */
    private static byte[] createMinimalValidJpegBytes() {
        return new byte[]{
                (byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0x00, 0x10, 0x4A, 0x46, 0x49, 0x46, 0x00, 0x01,
                0x01, 0x00, 0x00, 0x01, 0x00, 0x01, 0x00, 0x00, (byte) 0xFF, (byte) 0xDB, 0x00, 0x43, 0x00, 0x08,
                0x06, 0x06, 0x07, 0x06, 0x05, 0x08, 0x07, 0x07, 0x07, 0x09, 0x09, 0x08, 0x0A, 0x0C, 0x14, 0x0D,
                0x0C, 0x0B, 0x0B, 0x0C, 0x19, 0x12, 0x13, 0x0F, 0x14, 0x1D, 0x1A, 0x1F, 0x1E, 0x1D, 0x1A, 0x1C,
                0x1C, 0x20, 0x24, 0x2E, 0x27, 0x20, 0x22, 0x2C, 0x23, 0x1C, 0x1C, 0x28, 0x37, 0x29, 0x2C, 0x30,
                0x31, 0x34, 0x34, 0x34, 0x1F, 0x27, 0x39, 0x3D, 0x38, 0x32, 0x3C, 0x2E, 0x33, 0x34, 0x32,
                (byte) 0xFF, (byte) 0xC0, 0x00, 0x0B, 0x08, 0x00, 0x01, 0x00, 0x01, 0x01, 0x01, 0x11, 0x00,
                (byte) 0xFF, (byte) 0xC4, 0x00, 0x14, 0x00, 0x01, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
                0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x09, (byte) 0xFF, (byte) 0xC4, 0x00, 0x14, 0x10, 0x01,
                0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
                (byte) 0xFF, (byte) 0xDA, 0x00, 0x08, 0x01, 0x01, 0x00, 0x00, 0x3F, 0x00, 0x7F, 0x00,
                (byte) 0xFF, (byte) 0xD9
        };
    }
}
