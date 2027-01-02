package vn.edu.usth.hanoilens.shared;

import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Expression;
import java.text.Normalizer;

/** Diacritic- and case-insensitive Vietnamese text search helpers (PostgreSQL {@code translate}, no extension needed). */
public final class TextSearch {

    private static final String VN_ACCENTED =
            "áàảãạăắằẳẵặâấầẩẫậđéèẻẽẹêếềểễệíìỉĩịóòỏõọôốồổỗộơớờởỡợúùủũụưứừửữựýỳỷỹỵ";
    private static final String VN_PLAIN =
            "aaaaaaaaaaaaaaaaadeeeeeeeeeeeiiiiiooooooooooooooooouuuuuuuuuuuyyyyy";

    private TextSearch() {
    }

    /** Folds Vietnamese diacritics (including đ/Đ -> d), lower-cases, and collapses whitespace. */
    public static String normalize(String input) {
        if (input == null) {
            return "";
        }
        String nfd = Normalizer.normalize(input, Normalizer.Form.NFD);
        StringBuilder out = new StringBuilder(nfd.length());
        for (int i = 0; i < nfd.length(); i++) {
            char c = nfd.charAt(i);
            int type = Character.getType(c);
            if (type == Character.NON_SPACING_MARK) {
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

    /** Returns a LIKE pattern escaped with backslash for matching against {@link #folded}. */
    public static String likePattern(String query) {
        String norm = normalize(query)
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");
        return "%" + norm + "%";
    }

    /** SQL expression that lower-cases and folds Vietnamese diacritics on a text column. */
    public static Expression<String> folded(CriteriaBuilder cb, Expression<String> column) {
        return cb.function("translate", String.class,
                cb.lower(cb.coalesce(column, "")),
                cb.literal(VN_ACCENTED),
                cb.literal(VN_PLAIN));
    }
}
