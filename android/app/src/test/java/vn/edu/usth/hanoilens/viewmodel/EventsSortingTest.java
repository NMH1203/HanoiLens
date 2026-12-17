package vn.edu.usth.hanoilens.viewmodel;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.google.gson.Gson;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import vn.edu.usth.hanoilens.data.model.EventDto;

/** P12: ongoing events come first, then the rest by start time. Pure JVM test (no Android runtime needed). */
public class EventsSortingTest {

    private static EventDto event(String id, String status, String startsAt) {
        return new Gson().fromJson("{\"id\":\"" + id + "\",\"title\":\"" + id + "\",\"status\":\"" + status
                + "\",\"startsAt\":\"" + startsAt + "\",\"endsAt\":\"2031-12-31T00:00:00Z\"}", EventDto.class);
    }

    @Test
    public void ongoingEventsLeadAndTheRestKeepStartOrder() {
        List<EventDto> sorted = EventsViewModel.ongoingFirst(Arrays.asList(
                event("later", EventDto.SCHEDULED, "2031-03-01T00:00:00Z"),
                event("soon", EventDto.SCHEDULED, "2031-01-01T00:00:00Z"),
                event("running-b", EventDto.ONGOING, "2030-12-20T00:00:00Z"),
                event("running-a", EventDto.ONGOING, "2030-12-01T00:00:00Z")));

        assertEquals("running-a", sorted.get(0).getId());
        assertEquals("running-b", sorted.get(1).getId());
        assertEquals("soon", sorted.get(2).getId());
        assertEquals("later", sorted.get(3).getId());
    }

    @Test
    public void anEventWithoutAReadableStartGoesLastAndNothingCrashes() {
        List<EventDto> sorted = EventsViewModel.ongoingFirst(Arrays.asList(
                event("broken", EventDto.SCHEDULED, "not-a-date"),
                event("ok", EventDto.SCHEDULED, "2031-01-01T00:00:00Z")));
        assertEquals("ok", sorted.get(0).getId());
        assertEquals("broken", sorted.get(1).getId());
    }

    @Test
    public void sortingDoesNotChangeTheSourceList() {
        List<EventDto> source = Arrays.asList(event("b", EventDto.SCHEDULED, "2031-02-01T00:00:00Z"),
                event("a", EventDto.ONGOING, "2031-01-01T00:00:00Z"));
        EventsViewModel.ongoingFirst(source);
        assertEquals("b", source.get(0).getId());
        assertTrue(source.get(1).getStatus().equals(EventDto.ONGOING));
    }
}
