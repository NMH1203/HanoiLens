package vn.edu.usth.hanoilens.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class StampArtworkResolverTest {

    @Test
    public void resolvesHeritageAndLandmarkStampsByIdAndLabel() {
        assertEquals("file:///android_asset/stamps/ho_hoan_kiem_heritage.png",
                StampArtworkResolver.forHeritage("0193b6a0-0000-7000-8000-000000000003", "Hồ Hoàn Kiếm"));
        assertEquals("file:///android_asset/stamps/van_mieu_heritage.png",
                StampArtworkResolver.forHeritage("0193b6a0-0000-7000-8000-000000000001", null));
        assertEquals("file:///android_asset/stamps/khue_van_cac.png",
                StampArtworkResolver.forLandmark("0193b6a0-0001-7000-8000-000001000003", null));
        assertEquals("file:///android_asset/stamps/doan_mon.png",
                StampArtworkResolver.forLandmark(null, "Đoan Môn"));
        assertNull(StampArtworkResolver.forHeritage("0193b6a0-0000-7000-8000-00000000000a", "Nhà hát Lớn Hà Nội"));
    }
}
