package vn.edu.usth.hanoilens.ui.journal;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.recyclerview.widget.RecyclerView;
import com.bumptech.glide.Glide;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import vn.edu.usth.hanoilens.R;
import vn.edu.usth.hanoilens.util.StampArtworkResolver;

/**
 * Swipeable ViewPager2 adapter for P36b Step 2 (Figma v3 Section 02d): lets users swipe left/right
 * across 4 built-in HanoiLens album layout styles populated live with their selected photos.
 */
public class AlbumStylePreviewAdapter extends RecyclerView.Adapter<AlbumStylePreviewAdapter.StyleHolder> {

    public enum AlbumStyle {
        HERITAGE("BY_DESTINATION", R.string.album_layout_heritage, R.string.album_style_heritage_desc),
        POLAROID("POSTCARD", R.string.album_layout_postcard, R.string.album_style_postcard_desc),
        FILM("FILM", R.string.album_layout_film, R.string.album_style_film_desc),
        ROLL("TIMELINE", R.string.album_layout_timeline, R.string.album_style_roll_desc);

        public final String backendLayout;
        @StringRes public final int nameRes;
        @StringRes public final int descRes;

        AlbumStyle(String backendLayout, @StringRes int nameRes, @StringRes int descRes) {
            this.backendLayout = backendLayout;
            this.nameRes = nameRes;
            this.descRes = descRes;
        }
    }

    private static final DateTimeFormatter DOT_DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");
    private static final DateTimeFormatter SLASH_DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private final List<String> photoUrls = new ArrayList<>();
    private String title = "";
    private String subtitle = "";
    @Nullable private String destinationId;
    private int rollFrameIndex = 0;

    public void updatePreviewData(@NonNull String albumTitle,
                                  @NonNull String locationSubtitle,
                                  @Nullable String primaryDestinationId,
                                  @NonNull List<String> selectedPhotoUrls) {
        this.title = albumTitle;
        this.subtitle = locationSubtitle;
        this.destinationId = primaryDestinationId;
        this.photoUrls.clear();
        this.photoUrls.addAll(selectedPhotoUrls);
        if (rollFrameIndex >= Math.max(1, photoUrls.size())) {
            rollFrameIndex = 0;
        }
        notifyDataSetChanged();
    }

    public AlbumStyle getStyleAt(int position) {
        AlbumStyle[] all = AlbumStyle.values();
        int safe = Math.max(0, Math.min(position, all.length - 1));
        return all[safe];
    }

    @Override
    public int getItemViewType(int position) {
        return position;
    }

    @Override
    public int getItemCount() {
        return AlbumStyle.values().length;
    }

    @NonNull
    @Override
    public StyleHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        LayoutInflater inflater = LayoutInflater.from(parent.getContext());
        AlbumStyle style = getStyleAt(viewType);
        int layoutRes;
        switch (style) {
            case POLAROID:
                layoutRes = R.layout.item_album_style_polaroid;
                break;
            case FILM:
                layoutRes = R.layout.item_album_style_film;
                break;
            case ROLL:
                layoutRes = R.layout.item_album_style_roll;
                break;
            case HERITAGE:
            default:
                layoutRes = R.layout.item_album_style_heritage;
                break;
        }
        return new StyleHolder(inflater.inflate(layoutRes, parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull StyleHolder holder, int position) {
        AlbumStyle style = getStyleAt(position);
        Context ctx = holder.itemView.getContext();
        String safeTitle = title.trim().isEmpty() ? ctx.getString(R.string.album_default_title) : title.trim();
        String todayDot = DOT_DATE.format(LocalDate.now());
        String todaySlash = SLASH_DATE.format(LocalDate.now());
        String displaySub = subtitle.trim().isEmpty()
                ? ctx.getString(R.string.journal_photo_count, photoUrls.size()) + " · " + todaySlash
                : subtitle + " · " + todaySlash;

        String stampUri = StampArtworkResolver.forHeritage(destinationId, subtitle);
        if (stampUri == null) {
            stampUri = StampArtworkResolver.forHeritage("0193b6a0-0000-7000-8000-000000000001", null);
        }

        switch (style) {
            case HERITAGE:
                bindHeritage(holder.itemView, safeTitle, displaySub, stampUri, ctx);
                break;
            case POLAROID:
                bindPolaroid(holder.itemView, safeTitle, displaySub, todayDot, stampUri, ctx);
                break;
            case FILM:
                bindFilm(holder.itemView, safeTitle, todaySlash);
                break;
            case ROLL:
                bindRoll(holder.itemView, safeTitle, displaySub, todaySlash, stampUri);
                break;
        }
    }

    private void bindHeritage(View root, String safeTitle, String displaySub, @Nullable String stampUri, Context ctx) {
        setText(root, R.id.tv_style_title, safeTitle);
        setText(root, R.id.tv_style_subtitle, displaySub);
        setText(root, R.id.tv_style_quote, ctx.getString(R.string.album_heritage_default_quote));
        loadStamp(root.findViewById(R.id.iv_style_stamp), stampUri);
        loadPhoto(root.findViewById(R.id.iv_style_photo_1), photoAt(0));
        loadPhoto(root.findViewById(R.id.iv_style_photo_2), photoAt(1));
        loadPhoto(root.findViewById(R.id.iv_style_photo_3), photoAt(2));
    }

    private void bindPolaroid(View root, String safeTitle, String displaySub, String todayDot,
                              @Nullable String stampUri, Context ctx) {
        setText(root, R.id.tv_style_kicker, ctx.getString(R.string.album_polaroid_kicker, todayDot));
        setText(root, R.id.tv_style_title, safeTitle);
        setText(root, R.id.tv_style_subtitle, displaySub);
        loadStamp(root.findViewById(R.id.iv_style_stamp), stampUri);
        loadPhoto(root.findViewById(R.id.iv_style_photo_1), photoAt(0));
        View insetCard = root.findViewById(R.id.card_polaroid_inset);
        if (photoUrls.size() > 1) {
            insetCard.setVisibility(View.VISIBLE);
            loadPhoto(root.findViewById(R.id.iv_style_photo_2), photoAt(1));
        } else {
            insetCard.setVisibility(View.GONE);
        }
    }

    private void bindFilm(View root, String safeTitle, String todaySlash) {
        String exp = String.format(Locale.US, "%02d", Math.max(1, photoUrls.size()));
        setText(root, R.id.tv_film_header, "HANOI LENS 400  ·  " + todaySlash + "  ·  EXP " + exp);
        String upperTitle = safeTitle.toUpperCase(Locale.ROOT);
        setText(root, R.id.tv_film_code_1, "01A  ·  " + upperTitle);
        setText(root, R.id.tv_film_code_2, "02A  ·  HÀ NỘI");
        setText(root, R.id.tv_film_code_3, "03A  ·  KỶ NIỆM");
        loadPhoto(root.findViewById(R.id.iv_style_photo_1), photoAt(0));
        loadPhoto(root.findViewById(R.id.iv_style_photo_2), photoAt(1));
        loadPhoto(root.findViewById(R.id.iv_style_photo_3), photoAt(2));
        populateSprockets(root.findViewById(R.id.col_sprockets_left));
        populateSprockets(root.findViewById(R.id.col_sprockets_right));
    }

    private void bindRoll(View root, String safeTitle, String displaySub, String todaySlash, @Nullable String stampUri) {
        int total = Math.max(1, photoUrls.size());
        int current = rollFrameIndex % total;
        setText(root, R.id.tv_style_kicker, todaySlash + "  ·  Ảnh " + (current + 1) + " / " + total);
        setText(root, R.id.tv_style_title, safeTitle);
        setText(root, R.id.tv_style_subtitle, displaySub);
        loadStamp(root.findViewById(R.id.iv_style_stamp), stampUri);
        loadPhoto(root.findViewById(R.id.iv_style_photo_1), photoAt(current));
        populateRollSegments(root.findViewById(R.id.row_roll_progress), Math.min(6, total), Math.min(current, 5));

        root.setOnClickListener(v -> {
            if (photoUrls.size() > 1) {
                rollFrameIndex = (rollFrameIndex + 1) % photoUrls.size();
                notifyItemChanged(AlbumStyle.ROLL.ordinal());
            }
        });
    }

    private void populateSprockets(@Nullable LinearLayout column) {
        if (column == null || column.getChildCount() > 0) return;
        float d = column.getResources().getDisplayMetrics().density;
        for (int i = 0; i < 11; i++) {
            View hole = new View(column.getContext());
            hole.setBackgroundResource(R.drawable.bg_film_sprocket);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    Math.round(10 * d), Math.round(14 * d));
            lp.topMargin = i == 0 ? 0 : Math.round(14 * d);
            hole.setLayoutParams(lp);
            column.addView(hole);
        }
    }

    private void populateRollSegments(@Nullable LinearLayout row, int count, int activeIdx) {
        if (row == null) return;
        row.removeAllViews();
        float d = row.getResources().getDisplayMetrics().density;
        for (int i = 0; i < count; i++) {
            View seg = new View(row.getContext());
            seg.setBackgroundColor(i <= activeIdx ? 0xF5FFFFFF : 0x55FFFFFF);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
            if (i > 0) lp.setMarginStart(Math.round(4 * d));
            seg.setLayoutParams(lp);
            row.addView(seg);
        }
    }

    @Nullable
    private String photoAt(int idx) {
        if (photoUrls.isEmpty()) return null;
        return photoUrls.get(idx % photoUrls.size());
    }

    private static void setText(View root, int id, String text) {
        TextView tv = root.findViewById(id);
        if (tv != null) tv.setText(text);
    }

    private static void loadPhoto(@Nullable ImageView iv, @Nullable String uri) {
        if (iv == null) return;
        if (uri != null && !uri.isEmpty()) {
            Glide.with(iv)
                    .load(uri)
                    .placeholder(R.drawable.bg_cover_placeholder)
                    .centerCrop()
                    .into(iv);
        } else {
            iv.setImageResource(R.drawable.bg_cover_placeholder);
        }
    }

    private static void loadStamp(@Nullable ImageView iv, @Nullable String stampUri) {
        if (iv == null) return;
        if (stampUri != null && !stampUri.isEmpty()) {
            Glide.with(iv)
                    .load(stampUri)
                    .placeholder(R.drawable.illus_stamp_long_bien_small)
                    .fitCenter()
                    .into(iv);
        } else {
            iv.setImageResource(R.drawable.illus_stamp_long_bien_small);
        }
    }

    static final class StyleHolder extends RecyclerView.ViewHolder {
        StyleHolder(@NonNull View itemView) {
            super(itemView);
        }
    }
}
