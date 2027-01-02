package vn.edu.usth.hanoilens.util;

import androidx.annotation.Nullable;
import java.text.Normalizer;

/** Diacritic- and case-insensitive Vietnamese text matcher for offline search. */
public final class VietnameseSearch {

    private VietnameseSearch() {
    }

    /** Folds Vietnamese diacritics (including đ/Đ -> d), lower-cases, and collapses whitespace. */
    public static String normalize(@Nullable String input) {
        if (input == null) {
            return "";
        }
        String nfd = Normalizer.normalize(input, Normalizer.Form.NFD);
        StringBuilder out = new StringBuilder(nfd.length());
        for (int i = 0; i < nfd.length(); i++) {
            char c = nfd.charAt(i);
            if (Character.getType(c) == Character.NON_SPACING_MARK) {
                continue;
            }
            if (c == 'đ' || c == 'Đ') {
                out.append('d');
            } else {
                out.append(Character.toLowerCase(c));
            }
        }
        return out.toString().trim().replaceAll("\\s+", " ");
    }

    /** Returns true when {@code query} is blank or its folded text appears in any of {@code fields}. */
    public static boolean matches(@Nullable String query, @Nullable String... fields) {
        String needle = normalize(query);
        if (needle.isEmpty()) {
            return true;
        }
        if (fields == null) {
            return false;
        }
        for (String field : fields) {
            if (field != null && normalize(field).contains(needle)) {
                return true;
            }
        }
        return false;
    }
}
