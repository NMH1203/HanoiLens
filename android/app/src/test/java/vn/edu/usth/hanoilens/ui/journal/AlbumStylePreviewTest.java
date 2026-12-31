package vn.edu.usth.hanoilens.ui.journal;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import org.junit.Test;
import vn.edu.usth.hanoilens.ui.journal.AlbumStylePreviewAdapter.AlbumStyle;

/** Unit tests for the 4 swipeable album layout styles and device-photo tile metadata. */
public class AlbumStylePreviewTest {

    @Test
    public void swipeableStylesMapToValidBackendAlbumLayouts() {
        Set<String> validBackendLayouts = new HashSet<>(
                Arrays.asList("BY_DESTINATION", "POSTCARD", "FILM", "TIMELINE"));
        AlbumStyle[] styles = AlbumStyle.values();
        assertEquals(4, styles.length);
        assertEquals("BY_DESTINATION", AlbumStyle.HERITAGE.backendLayout);
        assertEquals("POSTCARD", AlbumStyle.POLAROID.backendLayout);
        assertEquals("FILM", AlbumStyle.FILM.backendLayout);
        assertEquals("TIMELINE", AlbumStyle.ROLL.backendLayout);
        for (AlbumStyle style : styles) {
            assertTrue("Unexpected backend layout: " + style.backendLayout,
                    validBackendLayouts.contains(style.backendLayout));
        }
    }

    @Test
    public void photoTileDistinguishesVisitAndDeviceImportedPhotos() {
        JournalPhotoAdapter.PhotoTile visitTile =
                new JournalPhotoAdapter.PhotoTile("p1", "v1", "https://img/1.jpg");
        JournalPhotoAdapter.PhotoTile deviceTile =
                new JournalPhotoAdapter.PhotoTile("device-1", null, "content://media/1", true);
        assertFalse(visitTile.fromDevice);
        assertTrue(deviceTile.fromDevice);
    }
}
