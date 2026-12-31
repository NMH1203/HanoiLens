package vn.edu.usth.hanoilens.util;

import androidx.annotation.Nullable;
import java.util.Collections;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Resolves real bundled landmark photographs in {@code assets/landmarks/*.jpg}
 * for P20 (Địa điểm) cards so every landmark renders an authentic full-bleed photo
 * without mixing circular stamp emblems or triggering remote rate limits.
 */
public final class LandmarkPhotoResolver {

    private static final String ASSET_PREFIX = "file:///android_asset/landmarks/";

    private static final Map<String, String> BY_LANDMARK_ID;
    private static final Map<String, String> BY_NORMALIZED_NAME;

    static {
        Map<String, String> idMap = new HashMap<>();
        // Văn Miếu - Quốc Tử Giám (12)
        idMap.put("0193b6a0-0001-7000-8000-000001000001", "van_mieu_mon.jpg");
        idMap.put("0193b6a0-0001-7000-8000-000001000002", "dai_trung_mon.jpg");
        idMap.put("0193b6a0-0001-7000-8000-000001000003", "khue_van_cac.jpg");
        idMap.put("0193b6a0-0001-7000-8000-000001000004", "thien_quang_tinh.jpg");
        idMap.put("0193b6a0-0001-7000-8000-000001000005", "bia_tien_si.jpg");
        idMap.put("0193b6a0-0001-7000-8000-000001000006", "dai_thanh_mon.jpg");
        idMap.put("0193b6a0-0001-7000-8000-000001000007", "dai_bai_duong.jpg");
        idMap.put("0193b6a0-0001-7000-8000-000001000008", "nha_thai_hoc.jpg");
        idMap.put("0193b6a0-0001-7000-8000-000001000009", "thai_hoc_mon.jpg");
        idMap.put("0193b6a0-0001-7000-8000-00000100000a", "lau_chuong_van_mieu.jpg");
        idMap.put("0193b6a0-0001-7000-8000-00000100000b", "lau_trong_van_mieu.jpg");
        idMap.put("0193b6a0-0001-7000-8000-00000100000c", "ho_van_phuong_dinh.jpg");

        // Hoàng thành Thăng Long (10)
        idMap.put("0193b6a0-0001-7000-8000-000002000001", "cot_co_ha_noi.jpg");
        idMap.put("0193b6a0-0001-7000-8000-000002000002", "doan_mon.jpg");
        idMap.put("0193b6a0-0001-7000-8000-000002000003", "dien_kinh_thien.jpg");
        idMap.put("0193b6a0-0001-7000-8000-000002000004", "nha_va_ham_d67.jpg");
        idMap.put("0193b6a0-0001-7000-8000-000002000005", "hau_lau.jpg");
        idMap.put("0193b6a0-0001-7000-8000-000002000006", "bac_mon.jpg");
        idMap.put("0193b6a0-0001-7000-8000-000002000007", "khu_khao_co_18_hoang_dieu.jpg");
        idMap.put("0193b6a0-0001-7000-8000-000002000008", "ham_cuc_co_yeu.jpg");
        idMap.put("0193b6a0-0001-7000-8000-000002000009", "lau_chuong_hoang_thanh.jpg");
        idMap.put("0193b6a0-0001-7000-8000-00000200000a", "lau_trong_hoang_thanh.jpg");

        // Hồ Hoàn Kiếm (12)
        idMap.put("0193b6a0-0001-7000-8000-000003000001", "thap_but.jpg");
        idMap.put("0193b6a0-0001-7000-8000-000003000002", "cau_the_huc.jpg");
        idMap.put("0193b6a0-0001-7000-8000-000003000003", "den_ngoc_son.jpg");
        idMap.put("0193b6a0-0001-7000-8000-000003000004", "thap_rua.jpg");
        idMap.put("0193b6a0-0001-7000-8000-000003000005", "thap_hoa_phong.jpg");
        idMap.put("0193b6a0-0001-7000-8000-000003000006", "buu_dien_ha_noi.jpg");
        idMap.put("0193b6a0-0001-7000-8000-000003000007", "kem_trang_tien.jpg");
        idMap.put("0193b6a0-0001-7000-8000-000003000008", "nha_hat_mua_roi_nuoc.jpg");
        idMap.put("0193b6a0-0001-7000-8000-000003000009", "tuong_dai_cam_tu_quan.jpg");
        idMap.put("0193b6a0-0001-7000-8000-00000300000a", "tuong_dai_ly_thai_to.jpg");
        idMap.put("0193b6a0-0001-7000-8000-00000300000b", "den_vua_le.jpg");
        idMap.put("0193b6a0-0001-7000-8000-00000300000c", "den_ba_kieu.jpg");
        BY_LANDMARK_ID = Collections.unmodifiableMap(idMap);

        Map<String, String> nameMap = new HashMap<>();
        nameMap.put("van mieu mon", "van_mieu_mon.jpg");
        nameMap.put("dai trung mon", "dai_trung_mon.jpg");
        nameMap.put("khue van cac", "khue_van_cac.jpg");
        nameMap.put("thien quang tinh", "thien_quang_tinh.jpg");
        nameMap.put("bia tien si", "bia_tien_si.jpg");
        nameMap.put("dai thanh mon", "dai_thanh_mon.jpg");
        nameMap.put("dai bai duong", "dai_bai_duong.jpg");
        nameMap.put("nha thai hoc", "nha_thai_hoc.jpg");
        nameMap.put("thai hoc mon", "thai_hoc_mon.jpg");
        nameMap.put("lau chuong van mieu", "lau_chuong_van_mieu.jpg");
        nameMap.put("lau trong van mieu", "lau_trong_van_mieu.jpg");
        nameMap.put("ho van - phuong dinh", "ho_van_phuong_dinh.jpg");
        nameMap.put("cot co ha noi", "cot_co_ha_noi.jpg");
        nameMap.put("doan mon", "doan_mon.jpg");
        nameMap.put("dien kinh thien", "dien_kinh_thien.jpg");
        nameMap.put("nha va ham d67", "nha_va_ham_d67.jpg");
        nameMap.put("hau lau", "hau_lau.jpg");
        nameMap.put("bac mon", "bac_mon.jpg");
        nameMap.put("khu khao co 18 hoang dieu", "khu_khao_co_18_hoang_dieu.jpg");
        nameMap.put("ham cuc co yeu", "ham_cuc_co_yeu.jpg");
        nameMap.put("lau chuong hoang thanh", "lau_chuong_hoang_thanh.jpg");
        nameMap.put("lau trong hoang thanh", "lau_trong_hoang_thanh.jpg");
        nameMap.put("thap but", "thap_but.jpg");
        nameMap.put("cau the huc", "cau_the_huc.jpg");
        nameMap.put("den ngoc son", "den_ngoc_son.jpg");
        nameMap.put("thap rua", "thap_rua.jpg");
        nameMap.put("thap hoa phong", "thap_hoa_phong.jpg");
        nameMap.put("buu dien ha noi", "buu_dien_ha_noi.jpg");
        nameMap.put("kem trang tien", "kem_trang_tien.jpg");
        nameMap.put("nha hat mua roi nuoc thang long", "nha_hat_mua_roi_nuoc.jpg");
        nameMap.put("tuong dai cam tu quan", "tuong_dai_cam_tu_quan.jpg");
        nameMap.put("tuong dai ly thai to", "tuong_dai_ly_thai_to.jpg");
        nameMap.put("khu tuong niem vua le thai to", "den_vua_le.jpg");
        nameMap.put("den vua le", "den_vua_le.jpg");
        nameMap.put("den ba kieu", "den_ba_kieu.jpg");
        BY_NORMALIZED_NAME = Collections.unmodifiableMap(nameMap);
    }

    private LandmarkPhotoResolver() {
    }

    /** Returns {@code file:///android_asset/landmarks/<file>.jpg} for a landmark, or {@code null}. */
    @Nullable
    public static String forLandmark(@Nullable String landmarkId, @Nullable String landmarkName) {
        if (landmarkId != null) {
            String file = BY_LANDMARK_ID.get(landmarkId.trim().toLowerCase(Locale.ROOT));
            if (file != null) {
                return ASSET_PREFIX + file;
            }
        }
        if (landmarkName != null && !landmarkName.trim().isEmpty()) {
            String norm = VietnameseSearch.normalize(landmarkName).replace("–", "-").replace("—", "-");
            String file = BY_NORMALIZED_NAME.get(norm);
            if (file != null) {
                return ASSET_PREFIX + file;
            }
        }
        return null;
    }
}
