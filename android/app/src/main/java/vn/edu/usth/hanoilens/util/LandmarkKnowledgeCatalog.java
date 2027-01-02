package vn.edu.usth.hanoilens.util;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Curated concise Vietnamese architectural profiles for all 34 flagship Hanoi landmarks
 * (Văn Miếu - Quốc Tử Giám, Hoàng thành Thăng Long, Hồ Hoàn Kiếm) powering the redesigned P24
 * Landmark Info screen (Figma v3 2335:2098).
 */
public final class LandmarkKnowledgeCatalog {

    public static final class Profile {
        @NonNull public final String category;
        @NonNull public final String eraValue;
        @NonNull public final String eraSub;
        @NonNull public final String structureValue;
        @NonNull public final String structureSub;
        @NonNull public final String locationValue;
        @NonNull public final String locationSub;
        @NonNull public final String intro;
        @NonNull public final List<String> highlights;
        @Nullable public final String quote;

        Profile(
                @NonNull String category,
                @NonNull String eraValue,
                @NonNull String eraSub,
                @NonNull String structureValue,
                @NonNull String structureSub,
                @NonNull String locationValue,
                @NonNull String locationSub,
                @NonNull String intro,
                @NonNull List<String> highlights,
                @Nullable String quote) {
            this.category = category;
            this.eraValue = eraValue;
            this.eraSub = eraSub;
            this.structureValue = structureValue;
            this.structureSub = structureSub;
            this.locationValue = locationValue;
            this.locationSub = locationSub;
            this.intro = intro;
            this.highlights = Collections.unmodifiableList(highlights);
            this.quote = quote;
        }
    }

    private static final Map<String, Profile> BY_ID;

    static {
        Map<String, Profile> m = new HashMap<>();

        // ---- Văn Miếu - Quốc Tử Giám (12) ----
        m.put("0193b6a0-0001-7000-8000-000001000001", new Profile(
                "Cổng di tích", "1070", "Trùng tu TK XIX", "Tam quan", "2 tầng · 3 cửa", "Mặt tiền", "Phố Quốc Tử Giám",
                "Cổng chính dẫn vào khu nội tự Văn Miếu – Quốc Tử Giám, mở đầu trục thần đạo uy nghiêm của trường đại học đầu tiên Việt Nam.",
                Arrays.asList(
                        "Xây bằng gạch vồ hai tầng, gồm một cửa chính lớn và hai cửa phụ hai bên.",
                        "Phía trước có tứ trụ đồ sộ và hai bia Hạ Mã khắc nhắc khách qua đường xuống ngựa tỏ lòng kính trọng.",
                        "Chạm nổi hình rồng, phượng và hai đôi hổ, nghê đá cổ kính."),
                "“Tôn sư trọng đạo, hiền tài là nguyên khí quốc gia.”"));

        m.put("0193b6a0-0001-7000-8000-000001000002", new Profile(
                "Cổng di tích", "Thời Lý", "Trùng tu 1805", "3 gian", "Gỗ lim · ngói mũi", "Khu 1 → 2", "Khu Nhập Đạo",
                "Cổng lớn dẫn từ khu Nhập Đạo vào khu Thành Đạt, thể hiện tinh thần trung dung, ngay thẳng của người học theo Nho giáo.",
                Arrays.asList(
                        "Kiến trúc gỗ ba gian lợp ngói mũi hài cổ truyền, hai bên có cổng Thành Đức và Đạt Tài.",
                        "Trên bờ nóc đắp nổi hình lưỡng long chầu nguyệt cùng hai cá chép hóa rồng ở hai đầu hồi.",
                        "Tạo điểm chuyển tiếp yên tĩnh giữa phố thị bên ngoài và không gian học thuật bên trong."),
                null));

        m.put("0193b6a0-0001-7000-8000-000001000003", new Profile(
                "Kiến trúc", "1805", "Triều Nguyễn", "2 tầng", "8 mái gỗ", "Sân thứ 2", "Khu nội tự",
                "Gác gỗ hai tầng tám mái được dựng năm 1805 dưới thời vua Gia Long, là biểu tượng văn hóa – giáo dục của Thăng Long – Hà Nội. Bốn ô cửa tròn bốn mặt tượng trưng cho ánh sáng sao Khuê soi rọi văn chương.",
                Arrays.asList(
                        "Tầng dưới: 4 trụ gạch vuông chạm hoa văn tinh xảo, biểu trưng cho hình vuông của Đất.",
                        "Tầng trên: kết cấu gỗ sơn son với 4 cửa tròn tỏa tia biểu trưng cho Trời và sao Khuê.",
                        "Biểu trưng Thủ đô: được chọn làm biểu tượng chính thức của Hà Nội từ năm 1997."),
                "“Khuê tinh sáng tỏ, văn chương thịnh vượng.”"));

        m.put("0193b6a0-0001-7000-8000-000001000004", new Profile(
                "Cảnh quan", "Thế kỷ XI", "Triều Lý", "Hồ vuông", "Lan can gạch", "Sân thứ 3", "Trước Bia Tiến sĩ",
                "Hồ nước hình vuông mang ý nghĩa ‘Giếng ánh sáng trời’, nằm ngay sau Khuê Văn Các để soi bóng bầu trời và tạo sự cân bằng phong thủy cho khu nội tự.",
                Arrays.asList(
                        "Hình vuông tượng trưng cho Đất, kết hợp với ô cửa tròn của Khuê Văn Các tượng trưng cho Trời.",
                        "Mặt nước phẳng lặng bao quanh bởi tường lan can gạch thấp, hai bên là vườn bia Tiến sĩ.",
                        "Giúp điều hòa vi khí hậu và tạo chiều sâu tĩnh lặng cho trục kiến trúc Văn Miếu."),
                null));

        m.put("0193b6a0-0001-7000-8000-000001000005", new Profile(
                "Di sản tư liệu", "1484–1780", "Lê Sơ – Lê Trung Hưng", "82 bia đá", "Rùa đá đỡ bia", "Sân thứ 3", "Hai bên giếng",
                "Quần thể 82 tấm bia đá khắc tên các vị Tiến sĩ đỗ đạt trong các khoa thi từ năm 1442 đến 1779, được UNESCO công nhận là Di sản Tư liệu Thế giới.",
                Arrays.asList(
                        "Mỗi bia đặt trên lưng một cụ rùa đá với tạo hình, hoa văn trán bia khác biệt theo từng triều đại.",
                        "Văn bia do các đại danh nho soạn thảo, ghi nhận vai trò hiền tài với hưng thịnh quốc gia.",
                        "Được công nhận là Bảo vật Quốc gia và Di sản Tư liệu Thế giới năm 2010."),
                "“Hiền tài là nguyên khí của quốc gia.”"));

        m.put("0193b6a0-0001-7000-8000-000001000006", new Profile(
                "Cổng di tích", "Thời Lý", "Trùng tu TK XIX", "3 gian", "Gỗ · 2 hàng cột", "Sân 3 → 4", "Khu Đại Thành",
                "Cánh cổng dẫn vào khu Bái Đường và điện thờ Khổng Tử, nơi các bậc nho sĩ xưa chỉnh đốn y phục trước khi vào hành lễ.",
                Arrays.asList(
                        "Kết cấu 3 gian với hai hàng cột gỗ lớn sơn son, mái lợp ngói mũi hài uy nghi.",
                        "Hai bên nối với cửa Kim Thanh và Ngọc Chấn, gợi âm thanh chuông khánh của lễ nhạc xưa.",
                        "Mở ra khoảng sân rộng lớn lát gạch Bát Tràng trước Đại Bái Đường."),
                null));

        m.put("0193b6a0-0001-7000-8000-000001000007", new Profile(
                "Kiến trúc", "Thế kỷ XI", "Kiến trúc chữ Công", "9 gian", "Gỗ sơn son", "Sân thứ 4", "Khu điện thờ",
                "Tòa nhà hành lễ lớn nằm ngay trước Thượng Điện thờ Khổng Tử và Tứ Phối, nơi tổ chức các nghi lễ tế Xuân – tế Thu trang nghiêm.",
                Arrays.asList(
                        "Kiến trúc 9 gian rộng lớn liên kết với Thượng Điện theo bố cục hình chữ Công truyền thống.",
                        "Lưu giữ bức đại tự ‘Vạn Thế Sư Biểu’ (Bậc thầy chuẩn mực của muôn đời) do vua Khang Hy đề tặng.",
                        "Hai bên có Tả Vu và Hữu Vu thờ 72 vị tiên hiền của Nho học."),
                null));

        m.put("0193b6a0-0001-7000-8000-000001000008", new Profile(
                "Kiến trúc", "1076", "Phục dựng 2000", "2 tầng", "Gỗ lim truyền thống", "Sân thứ 5", "Khu Thái Học",
                "Công trình trung tâm khu Quốc Tử Giám, nơi xưa kia đào tạo hoàng tử và nhân tài cả nước, nay là không gian tưởng niệm các bậc minh quân và nhà giáo lỗi lạc.",
                Arrays.asList(
                        "Gồm Tiền Đường và Hậu Đường hai tầng xây dựng bằng gỗ lim theo phong cách truyền thống Bắc Bộ.",
                        "Tầng trên thờ ba vị vua Lý Thánh Tông, Lý Nhân Tông, Lê Thánh Tông; tầng dưới thờ thầy Chu Văn An.",
                        "Thường xuyên diễn ra các hoạt động giáo dục, trưng bày về lịch sử khoa cử Việt Nam."),
                null));

        m.put("0193b6a0-0001-7000-8000-000001000009", new Profile(
                "Cổng di tích", "2000", "Phục dựng cổ truyền", "3 gian", "Gỗ · ngói mũi hài", "Sân 4 → 5", "Lối vào Thái Học",
                "Cổng nối từ khu điện thờ sang khu nhà Thái Học, đánh dấu ranh giới giữa không gian tế lễ Văn Miếu và không gian giảng học Quốc Tử Giám.",
                Arrays.asList(
                        "Kiến trúc gỗ ba gian cân đối hài hòa với tổng thể sân Thái Học phía sau.",
                        "Mở thẳng ra sân rộng nơi đặt Lầu Chuông, Lầu Trống và Tiền Đường nhà Thái Học."),
                null));

        m.put("0193b6a0-0001-7000-8000-00000100000a", new Profile(
                "Kiến trúc", "2000", "Khu Thái Học", "2 tầng", "8 mái gỗ", "Phía Đông", "Sân Thái Học",
                "Lầu treo đại hồng chung nằm bên trái sân nhà Thái Học, đối xứng với Lầu Trống tạo nên bố cục ‘tả chung hữu cổ’ truyền thống.",
                Arrays.asList(
                        "Treo quả chuông đồng lớn đúc theo kỹ thuật truyền thống nhân dịp kỷ niệm 990 năm Thăng Long.",
                        "Thiết kế hai tầng tám mái thanh thoát bằng gỗ lim, lợp ngói mũi hài."),
                null));

        m.put("0193b6a0-0001-7000-8000-00000100000b", new Profile(
                "Kiến trúc", "2000", "Khu Thái Học", "2 tầng", "8 mái gỗ", "Phía Tây", "Sân Thái Học",
                "Lầu treo trống sấm đặt đối xứng với Lầu Chuông tại sân nhà Thái Học, gợi nhớ hồi trống khai giảng và báo giờ của Quốc Tử Giám xưa.",
                Arrays.asList(
                        "Đặt chiếc trống sấm đường kính lớn làm từ gỗ mít và da trâu do làng nghề Đọi Tam chế tác.",
                        "Tạo thế cân bằng kiến trúc hài hòa cho toàn bộ khu vực sân thứ 5."),
                null));

        m.put("0193b6a0-0001-7000-8000-00000100000c", new Profile(
                "Cảnh quan", "Thời Lý", "Ngoại tự Văn Miếu", "Hồ & Đảo", "Gò Kim Châu", "Phía Nam", "Trước Văn Miếu Môn",
                "Hồ nước và Phương Đình trên gò Kim Châu nằm đối diện Văn Miếu Môn, xưa kia là nơi các nho sĩ tụ hội bình thơ, luận văn trước mỗi kỳ thi.",
                Arrays.asList(
                        "Giữa hồ có gò Kim Châu xây Phương Đình (nhà vuông tám mái) thanh nhã.",
                        "Là không gian văn hóa thường xuyên tổ chức Hội chữ Xuân và hoạt động thư pháp Hà Nội."),
                null));

        // ---- Hoàng thành Thăng Long (10) ----
        m.put("0193b6a0-0001-7000-8000-000002000001", new Profile(
                "Kiến trúc", "1812", "Triều Nguyễn", "Cao 33,4 m", "3 tầng đế · tháp 8 cạnh", "Phía Nam", "Đường Điện Biên Phủ",
                "Kỳ Đài Hà Nội được xây dựng năm 1812 dưới thời vua Gia Long, là một trong số ít công trình trong khu thành cổ Hà Nội còn nguyên vẹn qua hai thế kỷ.",
                Arrays.asList(
                        "Gồm 3 tầng đế hình chóp cụt xếp chồng và thân tháp hình bát giác có cầu thang xoắn ốc 54 bậc bên trong.",
                        "Các cửa vòm hướng Đông, Tây, Nam lần lượt khắc chữ Nghênh Húc, Hồi Quang, Hướng Minh.",
                        "Ngày 10/10/1954, lá cờ Tổ quốc lần đầu tung bay trên đỉnh Cột cờ mừng giải phóng Thủ đô."),
                "“Biểu tượng bất khuất giữa lòng kinh đô nghìn năm.”"));

        m.put("0193b6a0-0001-7000-8000-000002000002", new Profile(
                "Cổng thành", "TK XV–XIX", "Lê Sơ · Nguyễn", "5 cửa vòm", "Đá tảng & gạch vồ", "Trục chính tâm", "Nam Cấm thành",
                "Cổng chính phía Nam dẫn vào khu Cấm thành Thăng Long, nằm trên trục thần đạo nối thẳng từ Cột cờ Hà Nội tới nền Điện Kính Thiên.",
                Arrays.asList(
                        "Xây theo kiểu tường thành cổ với 5 lối đi vòm cuốn cân xứng; cửa giữa xưa dành riêng cho nhà vua.",
                        "Phía trên là lầu ngũ môn hai tầng mái lợp ngói lưu ly uy nghi.",
                        "Các hố khai quật gần chân cổng lộ rõ dấu tích sân gạch và đường ngự đạo thời Lý – Trần – Lê."),
                null));

        m.put("0193b6a0-0001-7000-8000-000002000003", new Profile(
                "Di tích trung tâm", "1428", "Triều Lê Sơ", "Nền điện", "Thềm rồng đá 9 bậc", "Trung tâm", "Trục chính tâm",
                "Trung tâm quyền lực thiêng liêng nhất của kinh đô Thăng Long xưa, nơi các triều đại cử hành đại lễ đăng quang, thiết triều và tiếp sứ thần.",
                Arrays.asList(
                        "Bảo tồn nguyên vẹn đôi lan can chạm rồng đá thời Lê Sơ (1467) uốn lượn mềm mại, được xếp hạng Bảo vật Quốc gia.",
                        "Phía sau nền điện còn đôi rồng đá thời Lê Trung Hưng mang nét điêu khắc khỏe khoắn.",
                        "Là điểm hội tụ linh khí của trục chính tâm Hoàng thành Thăng Long."),
                null));

        m.put("0193b6a0-0001-7000-8000-000002000004", new Profile(
                "Di tích lịch sử", "1967", "Kháng chiến chống Mỹ", "Nhà & hầm ngầm", "Bê tông chống bom", "Phía Bắc", "Sau Điện Kính Thiên",
                "Trụ sở làm việc bí mật của Bộ Chính trị và Quân ủy Trung ương giai đoạn 1968–1975, nơi đưa ra những quyết sách lịch sử dẫn tới Đại thắng mùa Xuân 1975.",
                Arrays.asList(
                        "Nhà D67 xây tường dày 60 cm, mái 3 lớp chống mảnh bom; tầng hầm nằm sâu 9 m với cửa thép kín hơi.",
                        "Lưu giữ nguyên vẹn phòng họp Bộ Chính trị, phòng làm việc Đại tướng Võ Nguyên Giáp và hệ thống điện thoại mật."),
                null));

        m.put("0193b6a0-0001-7000-8000-000002000005", new Profile(
                "Kiến trúc", "Thời Nguyễn", "Lầu Công Chúa", "3 tầng", "Kết hợp Á – Âu", "Phía Bắc", "Sau nhà D67",
                "Còn gọi là Tĩnh Bắc Lầu, tọa lạc phía sau trục trung tâm Hoàng thành, xưa dùng làm nơi nghỉ ngơi của hoàng hậu và các công chúa khi vua đi tuần du.",
                Arrays.asList(
                        "Kiến trúc 3 tầng mái uốn cong mềm mại, kết hợp hài hòa giữa đường nét cung đình phương Đông và kết cấu Pháp.",
                        "Giữ vai trò trấn giữ phía Bắc trục chính tâm di tích Hoàng thành."),
                null));

        m.put("0193b6a0-0001-7000-8000-000002000006", new Profile(
                "Cổng thành", "1805", "Chính Bắc Môn", "Vọng lâu", "Thành gạch cổ", "Phía Bắc", "Phố Phan Đình Phùng",
                "Cửa thành duy nhất còn tồn tại của thành Hà Nội thời Nguyễn, mang đậm dấu ấn lịch sử cuộc kháng chiến bảo vệ thành năm 1882.",
                Arrays.asList(
                        "Trên tường thành vẫn in hằn hai vết đạn đại bác của quân Pháp bắn vào thành năm 1882.",
                        "Phía trên cổng có lầu thờ hai vị Tổng đốc Nguyễn Tri Phương và Hoàng Diệu."),
                null));

        m.put("0193b6a0-0001-7000-8000-000002000007", new Profile(
                "Khảo cổ học", "TK VII–XIX", "Đa tầng văn hóa", "4 khu hố", "Tầng di chỉ chồng lớp", "Phía Tây", "18 Hoàng Diệu",
                "Khu khai quật khảo cổ lớn bậc nhất Việt Nam, hé lộ chuỗi tầng văn hóa liên tục suốt 13 thế kỷ từ thời Đại La, Lý, Trần, Lê đến Nguyễn.",
                Arrays.asList(
                        "Phát lộ hàng triệu hiện vật quý: đầu rồng đất nung, lá đề chim phượng, gốm sứ ngự dụng và giếng cổ.",
                        "Minh chứng trực quan hiếm có về sự nối tiếp liên tục của kinh đô Thăng Long."),
                null));

        m.put("0193b6a0-0001-7000-8000-000002000008", new Profile(
                "Di tích lịch sử", "1966", "Bộ Tổng tham mưu", "Hầm ngầm", "Bê tông cốt thép", "Cạnh D67", "Khu trung tâm",
                "Công trình hầm chỉ huy bí mật phục vụ công tác mã hóa và truyền đạt mệnh lệnh chiến lược của Cục Cơ yếu trong những năm chiến tranh ác liệt nhất.",
                Arrays.asList(
                        "Thiết kế kín chống bức xạ và sức ép bom đạn, đảm bảo thông tin liên lạc thông suốt 24/24.",
                        "Gắn liền cụm di tích cách mạng D67 trong lòng Hoàng thành."),
                null));

        m.put("0193b6a0-0001-7000-8000-000002000009", new Profile(
                "Kiến trúc", "Khu Hoàng thành", "Di sản Thế giới", "Lầu gỗ", "Mái ngói cổ", "Khu trung tâm", "Hoàng thành",
                "Công trình lầu chuông thuộc không gian trưng bày và nghi lễ trong khu di sản Hoàng thành Thăng Long, tạo điểm nhấn cảnh quan truyền thống.",
                Arrays.asList(
                        "Kiến trúc gỗ nhiều mái cổ truyền hài hòa với không gian Đoan Môn và Điện Kính Thiên.",
                        "Đối xứng với Lầu Trống tạo sự trang nghiêm cho khu trung tâm."),
                null));

        m.put("0193b6a0-0001-7000-8000-00000200000a", new Profile(
                "Kiến trúc", "Khu Hoàng thành", "Di sản Thế giới", "Lầu gỗ", "Mái ngói cổ", "Khu trung tâm", "Hoàng thành",
                "Công trình lầu trống đối xứng với Lầu Chuông trong quần thể Hoàng thành Thăng Long, gợi nhớ âm hưởng trống chầu và lễ nghi cung đình xưa.",
                Arrays.asList(
                        "Xây dựng theo tỷ lệ kiến trúc truyền thống Bắc Bộ với kết cấu cột gỗ và mái đao cong.",
                        "Góp phần hoàn thiện không gian văn hóa – lễ hội trong khu di sản."),
                null));

        // ---- Hồ Hoàn Kiếm (12) ----
        m.put("0193b6a0-0001-7000-8000-000003000001", new Profile(
                "Kiến trúc", "1865", "Nguyễn Văn Siêu", "5 tầng đá", "Đỉnh hình ngòi bút", "Bờ Đông Bắc", "Lối vào Đền Ngọc Sơn",
                "Ngọn tháp đá dựng trên núi Độc Tôn năm 1865 theo ý tưởng của danh sĩ Nguyễn Văn Siêu, tôn vinh truyền thống hiếu học và văn hiến Thăng Long.",
                Arrays.asList(
                        "Thân tháp gồm 5 tầng, đỉnh tạc hình ngòi bút lông vươn thẳng lên trời xanh.",
                        "Tầng giữa khắc 3 chữ Hán ‘Tả Thanh Thiên’ nghĩa là viết lên trời xanh.",
                        "Kết hợp với Đài Nghiên phía sau tạo thành biểu tượng bút nghiên độc đáo."),
                "“Tả Thanh Thiên — Viết lên trời xanh.”"));

        m.put("0193b6a0-0001-7000-8000-000003000002", new Profile(
                "Kiến trúc", "1865", "Nguyễn Văn Siêu", "15 nhịp", "Gỗ sơn son đỏ", "Bờ Đông Bắc", "Nối vào đảo Ngọc",
                "Cây cầu gỗ cong màu đỏ son nối bờ Đông Hồ Hoàn Kiếm với đảo Ngọc và đền Ngọc Sơn; ‘Thê Húc’ mang ý nghĩa ‘nơi đậu ánh sáng mặt trời buổi sớm’.",
                Arrays.asList(
                        "Gồm 15 nhịp với 32 chân cột gỗ tròn xếp đôi, uốn cong mềm mại như dáng con tôm trên mặt hồ xanh.",
                        "Màu đỏ son nổi bật tượng trưng cho sinh khí, niềm vui và ánh bình minh.",
                        "Hướng về phía Đông để đón trọn tia nắng sớm đầu tiên trên Hồ Gươm."),
                "“Thê Húc — Nơi ngưng tụ ánh sáng ban mai.”"));

        m.put("0193b6a0-0001-7000-8000-000003000003", new Profile(
                "Đền di tích", "Thế kỷ XIX", "Đảo Ngọc", "Quần thể đền", "Trấn Ba Đình · Điện thờ", "Đảo Ngọc", "Bắc Hồ Hoàn Kiếm",
                "Ngôi đền cổ linh thiêng nằm trên đảo Ngọc giữa Hồ Hoàn Kiếm, thờ Hưng Đạo Đại Vương Trần Quốc Tuấn và Văn Xương Đế Quân.",
                Arrays.asList(
                        "Kết hợp hài hòa giữa kiến trúc tâm linh truyền thống và cảnh quan mặt nước, cây cổ thụ.",
                        "Có đình Trấn Ba (đình chắn sóng) nhìn ra Tháp Rùa cùng không gian trưng bày tiêu bản cụ Rùa Hồ Gươm.",
                        "Là điểm đến không thể thiếu trong hành trình khám phá trung tâm Hà Nội."),
                null));

        m.put("0193b6a0-0001-7000-8000-000003000004", new Profile(
                "Biểu tượng", "1886", "Gò Rùa", "3 tầng", "Giao thoa Việt – Pháp", "Giữa hồ", "Gò Rùa Hồ Gươm",
                "Ngọn tháp cổ kính đứng trầm mặc trên gò đảo nhỏ giữa lòng Hồ Hoàn Kiếm, gắn liền với truyền thuyết vua Lê Lợi trả gươm báu cho Rùa Vàng.",
                Arrays.asList(
                        "Gồm 3 tầng thu nhỏ dần lên trên, mái cong mang dáng dấp truyền thống Việt Nam kết hợp cửa vòm cuốn kiểu Pháp.",
                        "Tầng dưới và tầng hai mở cửa vòm bốn mặt đón gió hồ, đỉnh tháp đắp nổi hai chữ ‘Quy Sơn Tháp’.",
                        "Trở thành hình ảnh quen thuộc và biểu tượng trữ tình nhất của Thủ đô Hà Nội."),
                "“Nước xanh in bóng Tháp Rùa ngàn năm.”"));

        m.put("0193b6a0-0001-7000-8000-000003000005", new Profile(
                "Kiến trúc", "1842", "Chùa Báo Ân xưa", "3 tầng gạch", "4 cửa vòm", "Bờ Đông Nam", "Phố Đinh Tiên Hoàng",
                "Dấu tích kiến trúc duy nhất còn sót lại của chùa Báo Ân bề thế thế kỷ XIX, đứng lặng lẽ bên bờ Đông Hồ Hoàn Kiếm.",
                Arrays.asList(
                        "Tháp gạch 3 tầng đế vuông, tầng 1 trổ 4 cửa vòm ứng với 4 hướng, mái chạm hình bát quái.",
                        "Tên các cửa gồm Báo Ân, Báo Nghĩa, Báo Đức, Báo Phúc nhắc về đạo lý uống nước nhớ nguồn."),
                null));

        m.put("0193b6a0-0001-7000-8000-000003000006", new Profile(
                "Kiến trúc", "1978", "Bờ Đông Hồ Gươm", "5 tầng", "Tháp đồng hồ 4 mặt", "75 Đinh Tiên Hoàng", "Đối diện Tháp Rùa",
                "Công trình biểu tượng của ngành bưu chính Việt Nam bên bờ Đông Hồ Gươm, nổi tiếng với chiếc đồng hồ lớn nhìn thẳng ra mặt hồ.",
                Arrays.asList(
                        "Tòa nhà mặt tiền rộng mang phong cách kiến trúc hiện đại giai đoạn cuối thế kỷ XX.",
                        "Tháp đồng hồ bốn mặt cùng dòng chữ ‘Bưu điện Hà Nội’ là điểm hẹn ký ức của nhiều thế hệ người Hà Nội."),
                null));

        m.put("0193b6a0-0001-7000-8000-000003000007", new Profile(
                "Ẩm thực · Di sản", "1958", "Phố Tràng Tiền", "Quán truyền thống", "Kem cốm · đậu xanh", "35 Tràng Tiền", "Nam Hồ Hoàn Kiếm",
                "Thương hiệu kem lâu đời bậc nhất Hà Nội ra đời năm 1958, gắn liền với ký ức văn hóa phố cổ và thói quen đứng ăn kem ngay tại sân quán.",
                Arrays.asList(
                        "Nổi tiếng với hương vị truyền thống đặc trưng như kem cốm, đậu xanh, ca cao, sữa dừa.",
                        "Nằm chỉ cách bờ Nam Hồ Hoàn Kiếm vài phút đi bộ trên con phố văn hóa Tràng Tiền."),
                null));

        m.put("0193b6a0-0001-7000-8000-000003000008", new Profile(
                "Nghệ thuật", "1969", "Múa rối nước", "Sân khấu nước", "Diễn quanh năm", "57B Đinh Tiên Hoàng", "Bờ Đông Bắc",
                "Nhà hát nổi tiếng nhất cả nước bảo tồn và trình diễn nghệ thuật múa rối nước dân gian đặc sắc của đồng bằng Bắc Bộ suốt 365 ngày trong năm.",
                Arrays.asList(
                        "Kết hợp sân khấu mặt nước, con rối gỗ sơn mài và dàn nhạc chèo truyền thống biểu diễn trực tiếp.",
                        "Tái hiện sinh động truyền thuyết trả gươm Hồ Gươm và đời sống làng quê Việt Nam."),
                null));

        m.put("0193b6a0-0001-7000-8000-000003000009", new Profile(
                "Tượng đài", "1984", "Tưởng niệm 1946", "Tượng đồng", "Chiến sĩ & thiếu nữ", "Vườn hoa Bà Kiệu", "Bờ Đông Bắc",
                "Tượng đài tưởng niệm những người con Hà Nội ‘Quyết tử để Tổ quốc quyết sinh’ trong 60 ngày đêm chiến đấu mùa đông năm 1946.",
                Arrays.asList(
                        "Khắc họa hình ảnh anh vệ quốc cầm bom ba càng và cô gái Hà Nội hiên ngang bên chiến lũy.",
                        "Đặt tại vườn hoa Đền Bà Kiệu nhìn thẳng sang Tháp Bút và đền Ngọc Sơn."),
                "“Quyết tử để Tổ quốc quyết sinh.”"));

        m.put("0193b6a0-0001-7000-8000-00000300000a", new Profile(
                "Tượng đài", "2004", "Kỷ niệm Thăng Long", "Cao 10,1 m", "Đồng nguyên khối", "Vườn hoa Lý Thái Tổ", "Bờ Đông Hồ Gươm",
                "Tượng đài đức vua Lý Thái Tổ – vị hoàng đế khai sáng kinh đô Thăng Long năm 1010, đặt trang trọng tại vườn hoa trung tâm bên bờ Đông Hồ Hoàn Kiếm.",
                Arrays.asList(
                        "Đúc bằng đồng nguyên khối nặng hơn 34 tấn, tay trái cầm Chiếu Dời Đô, tay phải chỉ xuống mảnh đất định đô.",
                        "Quảng trường rộng phía trước là không gian sinh hoạt văn hóa, lễ hội lớn của Thủ đô."),
                null));

        m.put("0193b6a0-0001-7000-8000-00000300000b", new Profile(
                "Đền · Tượng đài", "1896", "Tưởng niệm Lê Lợi", "Trụ tượng & Đền", "Hướng ra Tháp Rùa", "16 Lê Thái Tổ", "Bờ Tây Hồ Gươm",
                "Khu đền và tượng đài vua Lê Thái Tổ tọa lạc bên bờ Tây Hồ Hoàn Kiếm, tôn vinh vị anh hùng dân tộc gắn với truyền thuyết trả gươm báu.",
                Arrays.asList(
                        "Tượng vua Lê đúc đồng đặt trên trụ đá cao nhìn thẳng ra Tháp Rùa giữa mặt hồ.",
                        "Phía trong còn lưu giữ đình Nam Hương cổ kính và không gian cây xanh thanh tịnh."),
                null));

        m.put("0193b6a0-0001-7000-8000-00000300000c", new Profile(
                "Đền di tích", "TK XVII", "Thời Lê Trung Hưng", "Đền cổ", "Thờ Mẫu Liễu Hạnh", "59 Đinh Tiên Hoàng", "Đối diện Ngọc Sơn",
                "Ngôi đền cổ hơn 400 năm tuổi nằm bên bờ Đông Bắc Hồ Hoàn Kiếm, thờ Thánh Mẫu Liễu Hạnh và hai công chúa Quỳnh Hoa, Quế Nương.",
                Arrays.asList(
                        "Lưu giữ nhiều hiện vật quý như chuông đồng thời Cảnh Thịnh, hoành phi, câu đối và sắc phong cổ.",
                        "Tạo nên cụm di tích tâm linh – văn hóa đặc sắc cùng Đền Ngọc Sơn đối diện."),
                null));

        BY_ID = Collections.unmodifiableMap(m);
    }

    private LandmarkKnowledgeCatalog() {
    }

    @Nullable
    public static Profile findById(@Nullable String landmarkId) {
        if (landmarkId == null) {
            return null;
        }
        return BY_ID.get(landmarkId.trim().toLowerCase(Locale.ROOT));
    }
}
