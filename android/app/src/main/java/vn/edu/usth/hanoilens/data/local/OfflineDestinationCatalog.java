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
                    null, 90, 8, true, 0L),
            new DestinationEntity("0193b6a0-0000-7000-8000-000000000002", "hoang-thanh-thang-long",
                    "Hoàng thành Thăng Long", "CENTRAL", "Ba Đình",
                    "Trung tâm quyền lực của Việt Nam qua nhiều triều đại, Di sản Thế giới UNESCO.",
                    "https://upload.wikimedia.org/wikipedia/commons/thumb/4/41/Thang_Long_Citadel.jpg/960px-Thang_Long_Citadel.jpg",
                    null, 120, 7, true, 0L),
            new DestinationEntity("0193b6a0-0000-7000-8000-000000000003", "ho-hoan-kiem-den-ngoc-son",
                    "Hồ Hoàn Kiếm - Đền Ngọc Sơn", "CENTRAL", "Hoàn Kiếm",
                    "Hồ Gươm và đền Ngọc Sơn nằm giữa trung tâm lịch sử Hà Nội.",
                    "https://upload.wikimedia.org/wikipedia/commons/thumb/4/40/Ngoc_Son_Temple_on_Hoan_Kiem_Lake_%289753339805%29.jpg/960px-Ngoc_Son_Temple_on_Hoan_Kiem_Lake_%289753339805%29.jpg",
                    null, 60, 5, true, 0L),
            new DestinationEntity("0193b6a0-0000-7000-8000-000000000005", "chua-tran-quoc",
                    "Chùa Trấn Quốc", "NORTH", "Tây Hồ",
                    "Ngôi chùa cổ nằm trên một hòn đảo nhỏ ở Hồ Tây.",
                    "https://upload.wikimedia.org/wikipedia/commons/thumb/1/16/Tran_quoc_pagoda.jpg/960px-Tran_quoc_pagoda.jpg",
                    null, 45, 3, true, 0L),
            new DestinationEntity("0193b6a0-0000-7000-8000-00000000000a", "nha-hat-lon-ha-noi",
                    "Nhà hát Lớn Hà Nội", "CENTRAL", "Hoàn Kiếm",
                    "Công trình kiến trúc Pháp cổ, khánh thành năm 1911.",
                    "https://upload.wikimedia.org/wikipedia/commons/thumb/5/52/Hanoi_-_Opera_House.jpg/960px-Hanoi_-_Opera_House.jpg",
                    null, 60, 0, true, 0L),
            new DestinationEntity("0193b6a0-0000-7000-8000-00000000000c",
                    "lang-chu-tich-ho-chi-minh-quang-truong-ba-dinh",
                    "Lăng Chủ tịch Hồ Chí Minh - Quảng trường Ba Đình", "CENTRAL", "Ba Đình",
                    "Quảng trường nơi Chủ tịch Hồ Chí Minh đọc Tuyên ngôn Độc lập năm 1945.",
                    "https://upload.wikimedia.org/wikipedia/commons/thumb/0/0d/Hanoi%2C_Vietnam%2C_The_Ho_Chi_Minh_Mausoleum.jpg/960px-Hanoi%2C_Vietnam%2C_The_Ho_Chi_Minh_Mausoleum.jpg",
                    null, 60, 0, true, 0L));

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
            case "chua-mot-cot": return new MapPosition(21.0358, 105.8335);
            case "chua-tran-quoc": return new MapPosition(21.0458, 105.8369);
            case "den-quan-thanh": return new MapPosition(21.0429, 105.8366);
            case "nha-tu-hoa-lo": return new MapPosition(21.0253, 105.84645);
            case "o-quan-chuong": return new MapPosition(21.0370, 105.85295);
            case "thanh-co-loa": return new MapPosition(21.1155, 105.8735);
            case "nha-hat-lon-ha-noi": return new MapPosition(21.0245, 105.8576);
            case "nha-tho-lon-ha-noi": return new MapPosition(21.0287, 105.8489);
            case "lang-chu-tich-ho-chi-minh-quang-truong-ba-dinh":
                return new MapPosition(21.0368, 105.8347);
            case "khu-di-tich-phu-chu-tich": return new MapPosition(21.0390, 105.8324);
            case "den-bach-ma": return new MapPosition(21.03495, 105.8504);
            case "chua-lang": return new MapPosition(21.0236, 105.80015);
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
