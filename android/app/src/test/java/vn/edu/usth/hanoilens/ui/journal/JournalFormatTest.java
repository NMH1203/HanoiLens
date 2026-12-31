package vn.edu.usth.hanoilens.ui.journal;

import static org.junit.Assert.assertEquals;

import com.google.gson.Gson;
import org.junit.Test;
import vn.edu.usth.hanoilens.R;
import vn.edu.usth.hanoilens.data.model.JournalAlbumDto;

/** Dates are shown in Hanoi time and a status always maps to a label, whatever the phone's time zone is. */
public class JournalFormatTest {

    @Test
    public void anInstantIsShownAsAHanoiDate() {
        assertEquals("15/12/2026", JournalFormat.date("2026-12-15T02:00:00Z"));
        assertEquals("16/12/2026", JournalFormat.date("2026-12-15T20:00:00Z"));   // 03:00 next day in Hanoi
    }

    @Test
    public void aMissingOrBrokenDateIsEmptyAndNeverCrashes() {
        assertEquals("", JournalFormat.date(null));
        assertEquals("", JournalFormat.date(""));
        assertEquals("", JournalFormat.date("yesterday"));
    }

    @Test
    public void everyStatusHasALabelAndUnknownMeansEnded() {
        assertEquals(R.string.jr_status_active, JournalFormat.statusLabel("ACTIVE"));
        assertEquals(R.string.jr_status_paused, JournalFormat.statusLabel("PAUSED"));
        assertEquals(R.string.jr_status_ended, JournalFormat.statusLabel("ENDED"));
        assertEquals(R.string.jr_status_ended, JournalFormat.statusLabel("SOMETHING_NEW"));
    }

    private static JournalAlbumDto album(String kind, String status) {
        return new Gson().fromJson("{\"id\":\"a\",\"kind\":\"" + kind + "\",\"status\":\"" + status + "\"}",
                JournalAlbumDto.class);
    }

    @Test
    public void anAlbumThatIsNotReadyShowsThatBeforeItsKind() {
        assertEquals(R.string.jr_album_failed, AlbumAdapter.stateLabel(album("DESTINATION", "FAILED")));
        assertEquals(R.string.jr_album_processing, AlbumAdapter.stateLabel(album("JOURNEY", "PROCESSING")));
        assertEquals(R.string.jr_album_processing, AlbumAdapter.stateLabel(album("JOURNEY", "PENDING")));
        assertEquals(R.string.jr_album_auto, AlbumAdapter.stateLabel(album("DESTINATION", "READY")));
        assertEquals(R.string.jr_album_mine, AlbumAdapter.stateLabel(album("JOURNEY", "READY")));
    }
}
