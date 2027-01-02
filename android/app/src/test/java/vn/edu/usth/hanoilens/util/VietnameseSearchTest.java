package vn.edu.usth.hanoilens.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class VietnameseSearchTest {

    @Test
    public void normalizesDiacriticsAndStrokeD() {
        assertEquals("van mieu - quoc tu giam", VietnameseSearch.normalize("Văn Miếu - Quốc Tử Giám"));
        assertEquals("ba dinh", VietnameseSearch.normalize("Ba Đình"));
        assertEquals("den ngoc son", VietnameseSearch.normalize("Đền Ngọc Sơn"));
    }

    @Test
    public void matchesWithAndWithoutDiacriticsAcrossFields() {
        assertTrue(VietnameseSearch.matches("van mieu", "Văn Miếu - Quốc Tử Giám", "Đống Đa"));
        assertTrue(VietnameseSearch.matches("ba dinh", "Hoàng thành Thăng Long", "Ba Đình"));
        assertTrue(VietnameseSearch.matches("ĐỀN NGỌC SƠN", "Hồ Hoàn Kiếm - Đền Ngọc Sơn", "Hoàn Kiếm"));
        assertFalse(VietnameseSearch.matches("co loa", "Văn Miếu - Quốc Tử Giám", "Đống Đa"));
    }
}
