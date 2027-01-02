package vn.edu.usth.hanoilens.util;

import androidx.annotation.Nullable;
import java.util.Collections;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import vn.edu.usth.hanoilens.BuildConfig;

/**
 * Resolves circular Hanoi Lens stamp artwork exported from Figma (page 2288:1913)
 * to local {@code file:///android_asset/stamps/*.png} URIs for instant offline/online rendering.
 */
public final class StampArtworkResolver {

    private static final String ASSET_PREFIX = "file:///android_asset/stamps/";

    private static final Map<String, String> BY_DESTINATION_ID;
    private static final Map<String, String> BY_LANDMARK_ID;
    private static final Map<String, String> BY_NORMALIZED_LABEL;
    private static final Map<String, String> LANDMARK_LABELS;
    private static final Map<String, String> DESTINATION_LABELS;

    static {
        Map<String, String> dest = new HashMap<>();
        dest.put("0193b6a0-0000-7000-8000-000000000001", "van_mieu_heritage.png");
        dest.put("0193b6a0-0000-7000-8000-000000000002", "hoang_thanh_heritage.png");
        dest.put("0193b6a0-0000-7000-8000-000000000003", "ho_hoan_kiem_heritage.png");
        BY_DESTINATION_ID = Collections.unmodifiableMap(dest);

        Map<String, String> lm = new HashMap<>();
        // Văn Miếu - Quốc Tử Giám
        lm.put("0193b6a0-0001-7000-8000-000001000001", "van_mieu_mon.png");
        lm.put("0193b6a0-0001-7000-8000-000001000002", "dai_trung_mon.png");
        lm.put("0193b6a0-0001-7000-8000-000001000003", "khue_van_cac.png");
        lm.put("0193b6a0-0001-7000-8000-000001000004", "thien_quang_tinh.png");
        lm.put("0193b6a0-0001-7000-8000-000001000005", "bia_tien_si.png");
        lm.put("0193b6a0-0001-7000-8000-000001000006", "dai_thanh_mon.png");
        lm.put("0193b6a0-0001-7000-8000-000001000007", "dai_bai_duong.png");
        lm.put("0193b6a0-0001-7000-8000-000001000008", "nha_thai_hoc.png");
        lm.put("0193b6a0-0001-7000-8000-000001000009", "thai_hoc_mon.png");
        lm.put("0193b6a0-0001-7000-8000-00000100000a", "lau_chuong_van_mieu.png");
        lm.put("0193b6a0-0001-7000-8000-00000100000b", "lau_trong_van_mieu.png");
        lm.put("0193b6a0-0001-7000-8000-00000100000c", "ho_van_phuong_dinh.png");
        // Hoàng thành Thăng Long
        lm.put("0193b6a0-0001-7000-8000-000002000001", "cot_co_ha_noi.png");
        lm.put("0193b6a0-0001-7000-8000-000002000002", "doan_mon.png");
        lm.put("0193b6a0-0001-7000-8000-000002000003", "dien_kinh_thien.png");
        lm.put("0193b6a0-0001-7000-8000-000002000004", "nha_va_ham_d67.png");
        lm.put("0193b6a0-0001-7000-8000-000002000005", "hau_lau.png");
        lm.put("0193b6a0-0001-7000-8000-000002000006", "bac_mon.png");
        lm.put("0193b6a0-0001-7000-8000-000002000007", "khu_khao_co_18_hoang_dieu.png");
        lm.put("0193b6a0-0001-7000-8000-000002000008", "ham_cuc_co_yeu.png");
        lm.put("0193b6a0-0001-7000-8000-000002000009", "lau_chuong_hoang_thanh.png");
        lm.put("0193b6a0-0001-7000-8000-00000200000a", "lau_trong_hoang_thanh.png");
        // Hồ Hoàn Kiếm
        lm.put("0193b6a0-0001-7000-8000-000003000001", "thap_but.png");
        lm.put("0193b6a0-0001-7000-8000-000003000002", "cau_the_huc.png");
        lm.put("0193b6a0-0001-7000-8000-000003000003", "den_ngoc_son.png");
        lm.put("0193b6a0-0001-7000-8000-000003000004", "thap_rua.png");
        lm.put("0193b6a0-0001-7000-8000-000003000005", "thap_hoa_phong.png");
        lm.put("0193b6a0-0001-7000-8000-000003000006", "buu_dien_ha_noi.png");
        lm.put("0193b6a0-0001-7000-8000-000003000007", "kem_trang_tien.png");
        lm.put("0193b6a0-0001-7000-8000-000003000008", "nha_hat_mua_roi_nuoc.png");
        lm.put("0193b6a0-0001-7000-8000-000003000009", "tuong_dai_cam_tu_quan.png");
        lm.put("0193b6a0-0001-7000-8000-00000300000a", "tuong_dai_ly_thai_to.png");
        lm.put("0193b6a0-0001-7000-8000-00000300000b", "den_vua_le.png");
        lm.put("0193b6a0-0001-7000-8000-00000300000c", "den_ba_kieu.png");
        BY_LANDMARK_ID = Collections.unmodifiableMap(lm);

        Map<String, String> byName = new HashMap<>();
        byName.put("van mieu - quoc tu giam", "van_mieu_heritage.png");
        byName.put("hoang thanh thang long", "hoang_thanh_heritage.png");
        byName.put("ho hoan kiem", "ho_hoan_kiem_heritage.png");
        byName.put("ho hoan kiem - den ngoc son", "ho_hoan_kiem_heritage.png");
        byName.put("van mieu mon", "van_mieu_mon.png");
        byName.put("dai trung mon", "dai_trung_mon.png");
        byName.put("khue van cac", "khue_van_cac.png");
        byName.put("thien quang tinh", "thien_quang_tinh.png");
        byName.put("bia tien si", "bia_tien_si.png");
        byName.put("dai thanh mon", "dai_thanh_mon.png");
        byName.put("dai bai duong", "dai_bai_duong.png");
        byName.put("nha thai hoc", "nha_thai_hoc.png");
        byName.put("thai hoc mon", "thai_hoc_mon.png");
        byName.put("lau chuong van mieu", "lau_chuong_van_mieu.png");
        byName.put("lau trong van mieu", "lau_trong_van_mieu.png");
        byName.put("cot co ha noi", "cot_co_ha_noi.png");
        byName.put("doan mon", "doan_mon.png");
        byName.put("dien kinh thien", "dien_kinh_thien.png");
        byName.put("nha va ham d67", "nha_va_ham_d67.png");
        byName.put("hau lau", "hau_lau.png");
        byName.put("bac mon", "bac_mon.png");
        byName.put("khu khao co 18 hoang dieu", "khu_khao_co_18_hoang_dieu.png");
        byName.put("ham cuc co yeu", "ham_cuc_co_yeu.png");
        byName.put("thap but", "thap_but.png");
        byName.put("cau the huc", "cau_the_huc.png");
        byName.put("den ngoc son", "den_ngoc_son.png");
        byName.put("thap rua", "thap_rua.png");
        byName.put("thap hoa phong", "thap_hoa_phong.png");
        byName.put("ho van - phuong dinh", "ho_van_phuong_dinh.png");
        byName.put("lau chuong hoang thanh", "lau_chuong_hoang_thanh.png");
        byName.put("lau trong hoang thanh", "lau_trong_hoang_thanh.png");
        byName.put("buu dien ha noi", "buu_dien_ha_noi.png");
        byName.put("kem trang tien", "kem_trang_tien.png");
        byName.put("nha hat mua roi nuoc", "nha_hat_mua_roi_nuoc.png");
        byName.put("nha hat mua roi nuoc thang long", "nha_hat_mua_roi_nuoc.png");
        byName.put("tuong dai cam tu quan", "tuong_dai_cam_tu_quan.png");
        byName.put("tuong dai ly thai to", "tuong_dai_ly_thai_to.png");
        byName.put("khu tuong niem vua le thai to", "den_vua_le.png");
        byName.put("den vua le", "den_vua_le.png");
        byName.put("den ba kieu", "den_ba_kieu.png");
        BY_NORMALIZED_LABEL = Collections.unmodifiableMap(byName);

        Map<String, String> dLabels = new HashMap<>();
        dLabels.put("0193b6a0-0000-7000-8000-000000000001", "Văn Miếu - Quốc Tử Giám");
        dLabels.put("0193b6a0-0000-7000-8000-000000000002", "Hoàng thành Thăng Long");
        dLabels.put("0193b6a0-0000-7000-8000-000000000003", "Hồ Hoàn Kiếm");
        DESTINATION_LABELS = Collections.unmodifiableMap(dLabels);

        Map<String, String> lLabels = new HashMap<>();
        lLabels.put("0193b6a0-0001-7000-8000-000001000001", "Văn Miếu Môn");
        lLabels.put("0193b6a0-0001-7000-8000-000001000002", "Đại Trung Môn");
        lLabels.put("0193b6a0-0001-7000-8000-000001000003", "Khuê Văn Các");
        lLabels.put("0193b6a0-0001-7000-8000-000001000004", "Thiên Quang Tỉnh");
        lLabels.put("0193b6a0-0001-7000-8000-000001000005", "Bia Tiến sĩ");
        lLabels.put("0193b6a0-0001-7000-8000-000001000006", "Đại Thành Môn");
        lLabels.put("0193b6a0-0001-7000-8000-000001000007", "Đại Bái Đường");
        lLabels.put("0193b6a0-0001-7000-8000-000001000008", "Nhà Thái Học");
        lLabels.put("0193b6a0-0001-7000-8000-000001000009", "Thái Học Môn");
        lLabels.put("0193b6a0-0001-7000-8000-00000100000a", "Lầu Chuông");
        lLabels.put("0193b6a0-0001-7000-8000-00000100000b", "Lầu Trống");
        lLabels.put("0193b6a0-0001-7000-8000-00000100000c", "Hồ Văn - Phương Đình");
        lLabels.put("0193b6a0-0001-7000-8000-000002000001", "Cột cờ Hà Nội");
        lLabels.put("0193b6a0-0001-7000-8000-000002000002", "Đoan Môn");
        lLabels.put("0193b6a0-0001-7000-8000-000002000003", "Điện Kính Thiên");
        lLabels.put("0193b6a0-0001-7000-8000-000002000004", "Nhà và hầm D67");
        lLabels.put("0193b6a0-0001-7000-8000-000002000005", "Hậu Lâu");
        lLabels.put("0193b6a0-0001-7000-8000-000002000006", "Bắc Môn");
        lLabels.put("0193b6a0-0001-7000-8000-000002000007", "Khu khảo cổ 18 Hoàng Diệu");
        lLabels.put("0193b6a0-0001-7000-8000-000002000008", "Hầm Cục Cơ yếu");
        lLabels.put("0193b6a0-0001-7000-8000-000002000009", "Lầu Chuông Hoàng Thành");
        lLabels.put("0193b6a0-0001-7000-8000-00000200000a", "Lầu Trống Hoàng Thành");
        lLabels.put("0193b6a0-0001-7000-8000-000003000001", "Tháp Bút");
        lLabels.put("0193b6a0-0001-7000-8000-000003000002", "Cầu Thê Húc");
        lLabels.put("0193b6a0-0001-7000-8000-000003000003", "Đền Ngọc Sơn");
        lLabels.put("0193b6a0-0001-7000-8000-000003000004", "Tháp Rùa");
        lLabels.put("0193b6a0-0001-7000-8000-000003000005", "Tháp Hòa Phong");
        lLabels.put("0193b6a0-0001-7000-8000-000003000006", "Bưu điện Hà Nội");
        lLabels.put("0193b6a0-0001-7000-8000-000003000007", "Kem Tràng Tiền");
        lLabels.put("0193b6a0-0001-7000-8000-000003000008", "Nhà hát Múa rối nước");
        lLabels.put("0193b6a0-0001-7000-8000-000003000009", "Tượng đài Cảm tử quân");
        lLabels.put("0193b6a0-0001-7000-8000-00000300000a", "Tượng đài Lý Thái Tổ");
        lLabels.put("0193b6a0-0001-7000-8000-00000300000b", "Đền Vua Lê");
        lLabels.put("0193b6a0-0001-7000-8000-00000300000c", "Đền Bà Kiệu");
        LANDMARK_LABELS = Collections.unmodifiableMap(lLabels);
    }

    private StampArtworkResolver() {
    }

    /** Resolves a heritage stamp by destination UUID or fallback label. */
    @Nullable
    public static String forHeritage(@Nullable String destinationId, @Nullable String label) {
        if (destinationId != null) {
            String file = BY_DESTINATION_ID.get(destinationId.trim().toLowerCase(Locale.ROOT));
            if (file != null) return ASSET_PREFIX + file;
        }
        return byLabel(label);
    }

    /** Resolves a landmark stamp by landmark UUID or fallback label. */
    @Nullable
    public static String forLandmark(@Nullable String landmarkId, @Nullable String label) {
        if (landmarkId != null) {
            String file = BY_LANDMARK_ID.get(landmarkId.trim().toLowerCase(Locale.ROOT));
            if (file != null) return ASSET_PREFIX + file;
        }
        return byLabel(label);
    }

    /**
     * Resolves artwork for P17 / API responses: prefers bundled local Figma PNG,
     * falling back to an absolute or server-relative API URL if present.
     */
    @Nullable
    public static String resolve(@Nullable String apiUrl, @Nullable String destinationId,
                                 @Nullable String landmarkId, @Nullable String label) {
        String local = landmarkId != null && !landmarkId.isEmpty()
                ? forLandmark(landmarkId, label)
                : forHeritage(destinationId, label);
        if (local != null) {
            return local;
        }
        if (apiUrl == null || apiUrl.trim().isEmpty()) {
            return null;
        }
        String trimmed = apiUrl.trim();
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://") || trimmed.startsWith("file://")) {
            return trimmed;
        }
        if (trimmed.startsWith("/")) {
            String base = BuildConfig.API_BASE_URL.replaceAll("/v1/?$", "");
            return base + trimmed;
        }
        return trimmed;
    }

    @Nullable
    public static String labelForLandmark(@Nullable String landmarkId) {
        if (landmarkId == null) return null;
        return LANDMARK_LABELS.get(landmarkId.trim().toLowerCase(Locale.ROOT));
    }

    @Nullable
    public static String labelForDestination(@Nullable String destinationId) {
        if (destinationId == null) return null;
        return DESTINATION_LABELS.get(destinationId.trim().toLowerCase(Locale.ROOT));
    }

    public static boolean hasDesignedArtwork(@Nullable String destinationId) {
        return destinationId != null && BY_DESTINATION_ID.containsKey(destinationId.trim().toLowerCase(Locale.ROOT));
    }

    @Nullable
    private static String byLabel(@Nullable String label) {
        if (label == null || label.trim().isEmpty()) {
            return null;
        }
        String norm = VietnameseSearch.normalize(label).replace("–", "-").replace("—", "-");
        String file = BY_NORMALIZED_LABEL.get(norm);
        return file == null ? null : ASSET_PREFIX + file;
    }
}
