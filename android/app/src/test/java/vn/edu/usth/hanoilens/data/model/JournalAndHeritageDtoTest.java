package vn.edu.usth.hanoilens.data.model;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.google.gson.Gson;
import org.junit.Test;

/** Unit tests for P18 HeritageDto additions and P32-P38 Album/Recap/VisitPhoto DTOs. */
public class JournalAndHeritageDtoTest {

    private final Gson gson = new Gson();

    @Test
    public void heritageDtoDeserializesOnSiteInfoFields() {
        String json = "{\"id\":\"d1\",\"name\":\"Văn Miếu\",\"district\":\"Đống Đa\",\"area\":\"CENTRAL\","
                + "\"summary\":\"Tóm tắt\",\"coverImageUrl\":\"https://img/vm.jpg\",\"bestTime\":\"MORNING\","
                + "\"estimatedMinutes\":60,\"landmarkCount\":10}";
        HeritageDto dto = gson.fromJson(json, HeritageDto.class);
        assertEquals("Đống Đa", dto.getDistrict());
        assertEquals("CENTRAL", dto.getArea());
        assertEquals("https://img/vm.jpg", dto.getCoverImageUrl());
        assertEquals("MORNING", dto.getBestTime());
        assertEquals(60, dto.getEstimatedMinutes());
    }

    @Test
    public void albumDtoComputesCoverPhotoAndCountsFromSections() {
        String json = "{\"id\":\"a1\",\"kind\":\"JOURNEY\",\"title\":\"Một sáng\",\"status\":\"READY\","
                + "\"layout\":\"TIMELINE\",\"sections\":[{\"destination\":{\"name\":\"Văn Miếu\"},"
                + "\"photos\":[{\"photoId\":\"p1\",\"imageUrl\":\"https://img/1.jpg\"},"
                + "{\"photoId\":\"p2\",\"imageUrl\":\"https://img/2.jpg\"}]}]}";
        AlbumDto dto = gson.fromJson(json, AlbumDto.class);
        assertTrue(dto.isJourney());
        assertTrue(dto.isReady());
        assertFalse(dto.isFailed());
        assertEquals("https://img/1.jpg", dto.getCoverUrl());
        assertEquals(2, dto.getPhotoCount());
    }

    @Test
    public void visitPhotoDtoFallsBackAcrossUrls() {
        VisitPhotoDto dto = gson.fromJson("{\"id\":\"p1\",\"status\":\"READY\",\"imageUrl\":\"https://img/full.jpg\"}",
                VisitPhotoDto.class);
        assertEquals("https://img/full.jpg", dto.getDisplayUrl());
        assertTrue(dto.isReadyForDisplay());
    }

    @Test
    public void visitPhotoDtoFiltersOutFailedOrUrlLessPhotos() {
        VisitPhotoDto failed = gson.fromJson("{\"id\":\"p2\",\"status\":\"FAILED\",\"imageUrl\":\"https://img/x.jpg\"}",
                VisitPhotoDto.class);
        VisitPhotoDto noUrl = gson.fromJson("{\"id\":\"p3\",\"status\":\"PROCESSING\"}", VisitPhotoDto.class);
        assertFalse(failed.isReadyForDisplay());
        assertFalse(noUrl.isReadyForDisplay());
    }
}
