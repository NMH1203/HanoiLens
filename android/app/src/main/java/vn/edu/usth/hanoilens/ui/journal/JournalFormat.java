package vn.edu.usth.hanoilens.ui.journal;

import android.content.Context;
import android.content.res.ColorStateList;
import android.widget.TextView;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import vn.edu.usth.hanoilens.R;
import vn.edu.usth.hanoilens.data.model.AlbumDto;
import vn.edu.usth.hanoilens.data.model.VisitDto;

/** Formatting and status pill helpers for Travel Journal and Album screens. */
final class JournalFormat {

    private static final ZoneId HANOI = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final DateTimeFormatter SHORT_DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter SHORT_TIME = DateTimeFormatter.ofPattern("HH:mm");

    private JournalFormat() {}

    static String shortDate(@Nullable String iso) {
        Instant instant = parse(iso);
        return instant == null ? "" : SHORT_DATE.format(instant.atZone(HANOI));
    }

    static String timeRange(@Nullable String startIso, @Nullable String endIso) {
        Instant start = parse(startIso);
        if (start == null) return "";
        String s = SHORT_TIME.format(start.atZone(HANOI));
        Instant end = parse(endIso);
        return end == null ? s : s + " – " + SHORT_TIME.format(end.atZone(HANOI));
    }

    static void bindVisitStatus(TextView pill, @Nullable String status) {
        Context ctx = pill.getContext();
        int labelRes;
        int bgColor;
        int fgColor;
        if (VisitDto.ACTIVE.equals(status)) {
            labelRes = R.string.journal_status_active;
            bgColor = R.color.secondary_container;
            fgColor = R.color.on_secondary_container;
        } else if (VisitDto.PAUSED.equals(status)) {
            labelRes = R.string.journal_status_paused;
            bgColor = R.color.warning_container;
            fgColor = R.color.on_warning_container;
        } else {
            labelRes = R.string.journal_status_ended;
            bgColor = R.color.surface_container_high;
            fgColor = R.color.on_surface_variant;
        }
        pill.setText(labelRes);
        pill.setBackgroundTintList(ColorStateList.valueOf(ContextCompat.getColor(ctx, bgColor)));
        pill.setTextColor(ContextCompat.getColor(ctx, fgColor));
    }

    static void bindProcessingStatus(TextView pill, @Nullable String status) {
        Context ctx = pill.getContext();
        int labelRes;
        int bgColor;
        int fgColor;
        if (AlbumDto.STATUS_READY.equals(status)) {
            labelRes = R.string.journal_status_ready;
            bgColor = R.color.success_container;
            fgColor = R.color.on_success_container;
        } else if (AlbumDto.STATUS_FAILED.equals(status)) {
            labelRes = R.string.journal_status_failed;
            bgColor = R.color.error_container;
            fgColor = R.color.on_error_container;
        } else {
            labelRes = R.string.journal_status_processing;
            bgColor = R.color.info_container;
            fgColor = R.color.on_info_container;
        }
        pill.setText(labelRes);
        pill.setBackgroundTintList(ColorStateList.valueOf(ContextCompat.getColor(ctx, bgColor)));
        pill.setTextColor(ContextCompat.getColor(ctx, fgColor));
    }

    static String layoutLabel(Context ctx, @Nullable String layout) {
        if ("BY_DESTINATION".equals(layout) || "HERITAGE".equals(layout)) {
            return ctx.getString(R.string.album_layout_heritage);
        }
        if ("POSTCARD".equals(layout)) return ctx.getString(R.string.album_layout_postcard);
        if ("FILM".equals(layout)) return ctx.getString(R.string.album_layout_film);
        return ctx.getString(R.string.album_layout_timeline);
    }

    @Nullable
    private static Instant parse(@Nullable String iso) {
        if (iso == null || iso.isEmpty()) return null;
        try {
            return Instant.parse(iso);
        } catch (Exception ignored) {
            return null;
        }
    }
}
