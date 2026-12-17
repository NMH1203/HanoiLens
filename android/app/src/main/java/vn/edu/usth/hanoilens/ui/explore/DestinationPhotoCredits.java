package vn.edu.usth.hanoilens.ui.explore;

import androidx.annotation.Nullable;

/** Selected Commons cover photos for the two featured Hanoi monuments. */
final class DestinationPhotoCredits {

    private static final String VAN_MIEU_ID = "0193b6a0-0000-7000-8000-000000000001";
    private static final String HOANG_THANH_ID = "0193b6a0-0000-7000-8000-000000000002";
    private static final String VAN_MIEU_COVER = "https://upload.wikimedia.org/wikipedia/commons/thumb/7/76/V%C4%83n_Mi%E1%BA%BFu_M%C3%B4n_VMQTG.jpg/960px-V%C4%83n_Mi%E1%BA%BFu_M%C3%B4n_VMQTG.jpg";
    private static final String HOANG_THANH_COVER = "https://upload.wikimedia.org/wikipedia/commons/thumb/4/41/Thang_Long_Citadel.jpg/960px-Thang_Long_Citadel.jpg";

    private DestinationPhotoCredits() {
    }

    @Nullable
    static String coverForDestination(String id) {
        if (VAN_MIEU_ID.equals(id)) return VAN_MIEU_COVER;
        if (HOANG_THANH_ID.equals(id)) return HOANG_THANH_COVER;
        return null;
    }

}
