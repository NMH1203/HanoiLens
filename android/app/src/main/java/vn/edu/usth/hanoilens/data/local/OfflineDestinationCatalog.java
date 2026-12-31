package vn.edu.usth.hanoilens.data.local;

import androidx.annotation.Nullable;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** Small local Hanoi catalogue used by Home and search while the destination API is unavailable. */
public final class OfflineDestinationCatalog {

    public static final class MapPosition {
        public final double latitude;
        public final double longitude;

        private MapPosition(double latitude, double longitude) {
            this.latitude = latitude;
            this.longitude = longitude;
        }
    }

    private static final List<DestinationEntity> DESTINATIONS = Arrays.asList(
            new DestinationEntity("0193b6a0-0000-7000-8000-000000000001", "van-mieu-quoc-tu-giam",
                    "Văn Miếu - Quốc Tử Giám", "CENTRAL", "Đống Đa",
                    "Nơi thờ Khổng Tử và đặt Quốc Tử Giám, trường đại học đầu tiên của Việt Nam.",
                    "https://upload.wikimedia.org/wikipedia/commons/thumb/7/76/V%C4%83n_Mi%E1%BA%BFu_M%C3%B4n_VMQTG.jpg/960px-V%C4%83n_Mi%E1%BA%BFu_M%C3%B4n_VMQTG.jpg",
                    null, 90, 12, true, 0L),
            new DestinationEntity("0193b6a0-0000-7000-8000-000000000002", "hoang-thanh-thang-long",
                    "Hoàng thành Thăng Long", "CENTRAL", "Ba Đình",
                    "Trung tâm quyền lực của Việt Nam qua nhiều triều đại, Di sản Thế giới UNESCO.",
                    "https://upload.wikimedia.org/wikipedia/commons/thumb/4/41/Thang_Long_Citadel.jpg/960px-Thang_Long_Citadel.jpg",
                    null, 120, 10, true, 0L),
            new DestinationEntity("0193b6a0-0000-7000-8000-000000000003", "ho-hoan-kiem-den-ngoc-son",
                    "Hồ Hoàn Kiếm", "CENTRAL", "Hoàn Kiếm",
                    "Gắn với truyền thuyết vua Lê Lợi trả gươm báu cho Rùa Vàng giữa trung tâm lịch sử Hà Nội.",
                    "https://thumb.wikimedia.org/wikipedia/commons/thumb/8/81/Hoan_Kiem_10082026.jpg/960px-Hoan_Kiem_10082026.jpg?utm_source=vi.wikipedia.org&utm_campaign=api&utm_content=thumbnail",
                    null, 60, 12, true, 0L));

    private OfflineDestinationCatalog() {
    }

    public static List<DestinationEntity> all() {
        return DESTINATIONS;
    }

    @Nullable
    public static DestinationEntity findById(@Nullable String id) {
        if (id == null) return null;
        for (DestinationEntity destination : DESTINATIONS) {
            if (id.equals(destination.getId())) return destination;
        }
        return null;
    }

    /** Public site positions used to keep featured map pins visible when polygon geofences have no center. */
    @Nullable
    public static MapPosition mapPosition(@Nullable String slug) {
        if (slug == null) return null;
        switch (slug) {
            case "van-mieu-quoc-tu-giam": return new MapPosition(21.028511, 105.835536);
            case "hoang-thanh-thang-long": return new MapPosition(21.0359, 105.8412);
            case "ho-hoan-kiem-den-ngoc-son": return new MapPosition(21.0288, 105.8524);
            default: return null;
        }
    }

    public static List<DestinationEntity> search(@Nullable String area, @Nullable String query) {
        String needle = normalize(query);
        List<DestinationEntity> matches = new ArrayList<>();
        for (DestinationEntity destination : DESTINATIONS) {
            if (area != null && !area.equals(destination.getArea())) continue;
            if (needle.isEmpty() || normalize(destination.getName()).contains(needle)
                    || normalize(destination.getSummary()).contains(needle)
                    || normalize(destination.getDistrict()).contains(needle)) {
                matches.add(destination);
            }
        }
        return matches;
    }

    private static String normalize(@Nullable String value) {
        if (value == null) return "";
        String decomposed = Normalizer.normalize(value.trim().toLowerCase(Locale.ROOT), Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "");
        return decomposed.replace('đ', 'd');
    }
}
