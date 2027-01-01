package vn.edu.usth.hanoilens.data.model;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import com.google.gson.Gson;
import org.junit.Test;

/** Parsing and counting rules of the Journal models (no Android runtime needed). */
public class JournalModelsTest {

    private final Gson gson = new Gson();

    @Test
    public void stampProgressCountsTheHeritageStampAndEveryLandmarkStamp() {
        DestinationStampsDto group = gson.fromJson("""
                {"destination":{"id":"d","name":"Văn Miếu"},
                 "heritageStamp":{"id":"h","collected":true,"collectedAt":"2026-12-15T02:00:00Z"},
                 "landmarkStamps":[{"id":"l1","landmarkId":"a","collected":true},
                                   {"id":"l2","landmarkId":"b","collected":false},
                                   {"id":"l3","landmarkId":"c","collected":false}]}
                """, DestinationStampsDto.class);

        assertEquals(4, group.total());
        assertEquals(2, group.collected());
        assertNull(group.getLandmarkStamps().get(1).getCollectedAt());
    }

    @Test
    public void aDestinationWithoutLandmarksStillCountsItsHeritageStamp() {
        DestinationStampsDto group = gson.fromJson(
                "{\"destination\":{\"id\":\"d\",\"name\":\"X\"},\"heritageStamp\":{\"id\":\"h\",\"collected\":false}}",
                DestinationStampsDto.class);
        assertEquals(1, group.total());
        assertEquals(0, group.collected());
    }

    @Test
    public void thePhotoGridPrefersAThumbnailAndSkipsVariantsStillProcessing() {
        JournalPhotoDto both = gson.fromJson("""
                {"id":"p","variants":[{"kind":"PREVIEW","status":"READY","url":"https://x/preview"},
                                      {"kind":"THUMBNAIL","status":"READY","url":"https://x/thumb"}]}
                """, JournalPhotoDto.class);
        assertEquals("https://x/thumb", both.thumbnailUrl());

        JournalPhotoDto previewOnly = gson.fromJson(
                "{\"id\":\"p\",\"variants\":[{\"kind\":\"PREVIEW\",\"status\":\"READY\",\"url\":\"https://x/preview\"}]}",
                JournalPhotoDto.class);
        assertEquals("https://x/preview", previewOnly.thumbnailUrl());

        JournalPhotoDto processing = gson.fromJson(
                "{\"id\":\"p\",\"variants\":[{\"kind\":\"THUMBNAIL\",\"status\":\"PENDING\"}]}", JournalPhotoDto.class);
        assertNull(processing.thumbnailUrl());
        assertNull(gson.fromJson("{\"id\":\"p\"}", JournalPhotoDto.class).thumbnailUrl());
    }

    @Test
    public void thePhotoGridPrefersLatestReadyEditOverOriginalThumbnail() {
        JournalPhotoDto edited = gson.fromJson("""
                {"id":"p","variants":[
                  {"kind":"THUMBNAIL","status":"READY","url":"https://x/thumb-orig"},
                  {"kind":"PREVIEW","status":"READY","url":"https://x/preview-orig"},
                  {"kind":"EDIT","status":"READY","url":"https://x/edit-1"},
                  {"kind":"EDIT","status":"READY","url":"https://x/edit-2"},
                  {"kind":"EDIT","status":"PROCESSING","url":"https://x/edit-pending"}
                ]}
                """, JournalPhotoDto.class);
        assertEquals("https://x/edit-2", edited.thumbnailUrl());
    }

    @Test
    public void unlockedLandmarkIdsComeFromTheVisitDetail() {
        VisitDetailDto visit = gson.fromJson("""
                {"id":"v","status":"ENDED","unlockedLandmarkCount":2,
                 "landmarks":[{"landmarkId":"a"},{"landmarkId":"b"}]}
                """, VisitDetailDto.class);
        assertEquals(2, visit.unlockedLandmarkIds().size());
        assertEquals(true, visit.unlockedLandmarkIds().contains("a"));
        assertEquals(0, gson.fromJson("{\"id\":\"v\"}", VisitDetailDto.class).unlockedLandmarkIds().size());
    }
}
