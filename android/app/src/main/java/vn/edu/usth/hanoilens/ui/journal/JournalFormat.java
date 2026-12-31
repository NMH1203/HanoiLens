package vn.edu.usth.hanoilens.ui.journal;

import android.content.Context;
import androidx.annotation.ColorRes;
import androidx.annotation.StringRes;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import vn.edu.usth.hanoilens.R;
import vn.edu.usth.hanoilens.data.model.NamedRefDto;
import vn.edu.usth.hanoilens.data.model.VisitDto;

/** Display rules of the Journal: dates in Hanoi time, status label and colour, progress line. */
final class JournalFormat {

    private static final ZoneId HANOI = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private JournalFormat() {
    }

    /** "15/12/2026" for an ISO-8601 instant, or "" when the text is missing or unreadable. */
    static String date(String iso) {
        if (iso == null || iso.isEmpty()) {
            return "";
        }
        try {
            return DATE.format(Instant.parse(iso).atZone(HANOI));
        } catch (DateTimeParseException ex) {
            return "";
        }
    }

    /** One date, or "start – end" when an ended visit spans two calendar days. */
    static String when(Context context, VisitDto visit) {
        String start = date(visit.getStartedAt());
        String end = date(visit.getEndedAt());
        if (end.isEmpty() || end.equals(start)) {
            return start;
        }
        return context.getString(R.string.jr_trip_when_range, start, end);
    }

    @StringRes
    static int statusLabel(String status) {
        if (VisitDto.ACTIVE.equals(status)) {
            return R.string.jr_status_active;
        }
        return VisitDto.PAUSED.equals(status) ? R.string.jr_status_paused : R.string.jr_status_ended;
    }

    @ColorRes
    static int statusColor(String status) {
        if (VisitDto.ACTIVE.equals(status)) {
            return R.color.success_container;
        }
        return VisitDto.PAUSED.equals(status) ? R.color.event_container : R.color.surface_container_high;
    }

    /** "3/10 công trình đã mở", or "3 công trình đã mở" when the total is not known. */
    static String progress(Context context, VisitDto visit) {
        int opened = visit.getUnlockedLandmarkCount();
        return visit.getLandmarkCount() > 0
                ? context.getString(R.string.jr_progress_of, opened, visit.getLandmarkCount())
                : context.getString(R.string.jr_progress_count, opened);
    }

    static String heritageName(Context context, VisitDto visit) {
        NamedRefDto destination = visit.getDestination();
        return destination == null || destination.getName() == null
                ? context.getString(R.string.jr_unknown_heritage) : destination.getName();
    }
}
