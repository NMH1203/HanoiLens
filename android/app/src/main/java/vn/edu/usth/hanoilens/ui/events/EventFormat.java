package vn.edu.usth.hanoilens.ui.events;

import android.content.Context;
import androidx.annotation.ColorRes;
import androidx.annotation.StringRes;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import vn.edu.usth.hanoilens.R;
import vn.edu.usth.hanoilens.data.model.EventDto;

/** Display rules for events: time range in Hanoi time, date badge, phase label and colour. */
final class EventFormat {

    private static final ZoneId HANOI = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private EventFormat() {
    }

    /** "15/12/2026 09:00 – 17:30" on one day, "15/12/2026 09:00 – 18/12/2026 17:30" across days. */
    static String when(EventDto e) {
        Instant start = e.start();
        Instant end = e.end();
        if (start == null) {
            return "";
        }
        ZonedDateTime s = start.atZone(HANOI);
        if (end == null || end.equals(start)) {
            return DATE_TIME.format(s);
        }
        ZonedDateTime f = end.atZone(HANOI);
        return s.toLocalDate().equals(f.toLocalDate())
                ? DATE_TIME.format(s) + " – " + TIME.format(f)
                : DATE_TIME.format(s) + " – " + DATE_TIME.format(f);
    }

    static String dayOfMonth(EventDto e) {
        Instant start = e.start();
        return start == null ? "" : String.format(java.util.Locale.US, "%02d", start.atZone(HANOI).getDayOfMonth());
    }

    static String shortMonth(Context context, EventDto e) {
        Instant start = e.start();
        return start == null ? "" : context.getString(R.string.evt_month_short, start.atZone(HANOI).getMonthValue());
    }

    static String date(Instant instant) {
        return instant == null ? "" : DATE.format(instant.atZone(HANOI));
    }

    @StringRes
    static int phaseLabel(String status) {
        if (EventDto.ONGOING.equals(status)) {
            return R.string.evt_phase_ongoing;
        }
        return EventDto.ENDED.equals(status) ? R.string.evt_phase_ended : R.string.evt_phase_scheduled;
    }

    @ColorRes
    static int phaseColor(String status) {
        if (EventDto.ONGOING.equals(status)) {
            return R.color.event;
        }
        return EventDto.ENDED.equals(status) ? R.color.surface_container_high : R.color.event_container;
    }

    @ColorRes
    static int phaseTextColor(String status) {
        if (EventDto.ONGOING.equals(status)) {
            return R.color.on_scrim;
        }
        return EventDto.ENDED.equals(status) ? R.color.on_surface_variant : R.color.event;
    }

    static String venueLine(Context context, EventDto e) {
        if (e.getVenue() == null || e.getVenue().getName() == null) {
            return context.getString(R.string.evt_venue_unknown);
        }
        String district = e.getVenue().getDistrict();
        return district == null || district.isEmpty() ? e.getVenue().getName()
                : e.getVenue().getName() + ", " + district;
    }

    /** "Văn Miếu – Quốc Tử Giám · 08:00–17:00" for the compact Figma v3 Event card. */
    static String venueAndTimeLine(Context context, EventDto e) {
        String venue = venueLine(context, e);
        Instant start = e.start();
        if (start == null) {
            return venue;
        }
        ZonedDateTime s = start.atZone(HANOI);
        Instant end = e.end();
        String timeRange = (end == null || end.equals(start))
                ? TIME.format(s)
                : TIME.format(s) + "–" + TIME.format(end.atZone(HANOI));
        return venue + " · " + timeRange;
    }
}
