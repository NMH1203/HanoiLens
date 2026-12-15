package vn.edu.usth.hanoilens.ui.events;

import static org.junit.Assert.assertEquals;

import com.google.gson.Gson;
import org.junit.Test;
import vn.edu.usth.hanoilens.data.model.EventDto;

/** Time ranges are shown in Hanoi time (UTC+7) whatever the phone's own time zone is. */
public class EventFormatTest {

    private static EventDto event(String startsAt, String endsAt) {
        return new Gson().fromJson("{\"id\":\"e\",\"title\":\"t\",\"status\":\"SCHEDULED\",\"startsAt\":\""
                + startsAt + "\",\"endsAt\":\"" + endsAt + "\"}", EventDto.class);
    }

    @Test
    public void aSameDayEventShowsTheDateOnce() {
        assertEquals("15/12/2026 09:00 – 17:30",
                EventFormat.when(event("2026-12-15T02:00:00Z", "2026-12-15T10:30:00Z")));
    }

    @Test
    public void aMultiDayEventShowsBothDates() {
        assertEquals("15/12/2026 09:00 – 18/12/2026 17:30",
                EventFormat.when(event("2026-12-15T02:00:00Z", "2026-12-18T10:30:00Z")));
    }

    @Test
    public void lateEveningInUtcIsTheNextMorningInHanoi() {
        assertEquals("16/12/2026 05:00 – 06:00",
                EventFormat.when(event("2026-12-15T22:00:00Z", "2026-12-15T23:00:00Z")));
    }

    @Test
    public void anUnreadableStartGivesAnEmptyString() {
        assertEquals("", EventFormat.when(event("oops", "2026-12-15T10:30:00Z")));
    }
}
