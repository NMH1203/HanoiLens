-- =============================================================================
-- V22 - Home screen content: cover photos, Vietnamese card summaries, test-data clean-up
--
-- 1. COVER photos. Nothing in V1-V21 ever inserted a reference_images row, so every destination came back with
--    coverImageUrl = null and the Explore cards showed an empty grey box. This adds one COVER row for each of the
--    six featured destinations, using the Wikimedia Commons photos the team already picked for the Android
--    offline catalogue. asset_url is the 960px Commons thumbnail; caption holds the credit line.
--    The other nine destinations have no photo yet and keep a null cover; add them the same way
--    (INSERT ... 'COVER') once a photo is chosen.
--    A destination that already has a COVER row is skipped, and the fixed ids make a re-run a no-op.
--
-- 2. Vietnamese summaries. destinations.summary is the text printed on the Explore cards; the seed (V9) wrote it
--    in English. Only summary changes here. history_text, architecture_text and significance_text stay as seeded.
--    A row is rewritten only while its summary still equals the V9 text, so an edit made through the admin
--    API is never overwritten.
--
-- 3. Test-data clean-up. MinioLiveIntegrationTest used to insert a featured "Chùa Một Cột" row (slug
--    cmc-<uuid>) on every run and never remove it; against a shared dev database these piled up above the
--    real, non-featured Chùa Một Cột on Home. Those rows are hidden (status DRAFT, not featured), never deleted,
--    because visits and photos from that test still reference them. On a clean database this matches nothing.
-- =============================================================================

-- ------------------------------------------------------------- 1. covers ----
INSERT INTO reference_images (id, destination_id, asset_url, caption, image_role)
SELECT CAST(v.id AS uuid), d.id, v.asset_url, v.caption, 'COVER'
FROM (VALUES
    ('0193b6a1-0000-7000-8000-000000000001', 'van-mieu-quoc-tu-giam', 'https://upload.wikimedia.org/wikipedia/commons/thumb/7/76/V%C4%83n_Mi%E1%BA%BFu_M%C3%B4n_VMQTG.jpg/960px-V%C4%83n_Mi%E1%BA%BFu_M%C3%B4n_VMQTG.jpg', 'Ảnh: Wikimedia Commons'),
    ('0193b6a1-0000-7000-8000-000000000002', 'hoang-thanh-thang-long', 'https://upload.wikimedia.org/wikipedia/commons/thumb/4/41/Thang_Long_Citadel.jpg/960px-Thang_Long_Citadel.jpg', 'Ảnh: Wikimedia Commons'),
    ('0193b6a1-0000-7000-8000-000000000003', 'ho-hoan-kiem-den-ngoc-son', 'https://upload.wikimedia.org/wikipedia/commons/thumb/4/40/Ngoc_Son_Temple_on_Hoan_Kiem_Lake_%289753339805%29.jpg/960px-Ngoc_Son_Temple_on_Hoan_Kiem_Lake_%289753339805%29.jpg', 'Ảnh: Wikimedia Commons'),
    ('0193b6a1-0000-7000-8000-000000000005', 'chua-tran-quoc', 'https://upload.wikimedia.org/wikipedia/commons/thumb/1/16/Tran_quoc_pagoda.jpg/960px-Tran_quoc_pagoda.jpg', 'Ảnh: Wikimedia Commons'),
    ('0193b6a1-0000-7000-8000-00000000000a', 'nha-hat-lon-ha-noi', 'https://upload.wikimedia.org/wikipedia/commons/thumb/5/52/Hanoi_-_Opera_House.jpg/960px-Hanoi_-_Opera_House.jpg', 'Ảnh: Wikimedia Commons'),
    ('0193b6a1-0000-7000-8000-00000000000c', 'lang-chu-tich-ho-chi-minh-quang-truong-ba-dinh', 'https://upload.wikimedia.org/wikipedia/commons/thumb/0/0d/Hanoi%2C_Vietnam%2C_The_Ho_Chi_Minh_Mausoleum.jpg/960px-Hanoi%2C_Vietnam%2C_The_Ho_Chi_Minh_Mausoleum.jpg', 'Ảnh: Wikimedia Commons')
) AS v(id, slug, asset_url, caption)
JOIN destinations d ON d.slug = v.slug
WHERE NOT EXISTS (SELECT 1 FROM reference_images r
                  WHERE r.destination_id = d.id AND r.image_role = 'COVER')
ON CONFLICT (id) DO NOTHING;

-- ------------------------------------------------- 2. Vietnamese summaries ----
UPDATE destinations d
SET summary = v.new_summary, updated_at = now()
FROM (VALUES
    ('van-mieu-quoc-tu-giam',
     'Temple of Literature: Hanoi''s temple to Confucius (1070) and Vietnam''s first national university (1076).',
     'Văn Miếu lập năm 1070 để thờ Khổng Tử; năm 1076 Quốc Tử Giám mở tại đây, là trường đại học đầu tiên của Việt Nam. 82 bia tiến sĩ là Di sản tư liệu thế giới của UNESCO.'),
    ('hoang-thanh-thang-long',
     'Imperial Citadel of Thăng Long, political centre of Vietnam for thirteen centuries and a UNESCO World Heritage Site.',
     'Hoàng thành xây năm 1010 khi vua Lý Thái Tổ dời đô về Thăng Long, là trung tâm quyền lực dưới các triều Lý, Trần, Lê. Di sản Thế giới UNESCO từ năm 2010.'),
    ('ho-hoan-kiem-den-ngoc-son',
     'Lake of the Returned Sword and the Temple of the Jade Mountain, the historic heart of Hanoi.',
     'Gắn với truyền thuyết vua Lê Lợi trả gươm báu cho Rùa Vàng. Đền Ngọc Sơn nằm trên đảo Ngọc, nối với bờ bằng cầu Thê Húc màu đỏ giữa trung tâm lịch sử Hà Nội.'),
    ('chua-mot-cot',
     'One Pillar Pagoda, a lotus-shaped shrine on a single pillar first built in 1049.',
     'Vua Lý Thái Tông cho dựng năm 1049 sau giấc mơ thấy Quan Âm ngồi trên đài sen. Ngôi chùa gỗ nhỏ đặt trên một cột đá giữa hồ sen, được xây lại năm 1955 theo thiết kế cũ.'),
    ('chua-tran-quoc',
     'Trấn Quốc Pagoda, Hanoi''s oldest pagoda, on an islet of West Lake.',
     'Ngôi chùa cổ nhất Hà Nội, khởi dựng từ thế kỷ 6 và dời ra đảo nhỏ trên Hồ Tây năm 1615. Bảo tháp Lục Độ Đài Sen cao 15 mét có sáu mươi sáu tượng Phật.'),
    ('den-quan-thanh',
     'Quán Thánh Temple, the northern guardian temple of Thăng Long, dedicated to Huyền Thiên Trấn Vũ.',
     'Một trong Thăng Long Tứ Trấn, trấn giữ phía bắc kinh thành và thờ Huyền Thiên Trấn Vũ. Pho tượng đồng đen đúc năm 1677 cao 3,96 mét, nặng khoảng bốn tấn.'),
    ('nha-tu-hoa-lo',
     'Hỏa Lò Prison, built by the French colonial government in 1896, now a museum.',
     'Nhà tù do thực dân Pháp xây năm 1896 để giam các chiến sĩ cách mạng Việt Nam; thời chiến tranh từng giam phi công Mỹ. Phần còn lại nay là bảo tàng.'),
    ('o-quan-chuong',
     'Quan Chưởng Gate, the last surviving gate of the old Hanoi city wall (1817).',
     'Cửa ô cuối cùng còn lại của tường thành Hà Nội xưa, xây lại năm 1817. Tên gọi nhắc đến viên quan chỉ huy cuộc chống Pháp ở cửa ô này năm 1873.'),
    ('thanh-co-loa',
     'Cổ Loa Citadel, the spiral-walled capital of King An Dương Vương (3rd century BC).',
     'Kinh đô nước Âu Lạc thời An Dương Vương (thế kỷ 3 TCN) và của Ngô Quyền năm 939. Còn dấu tích ba vòng thành đất xếp xoáy ốc, gắn với truyền thuyết nỏ thần và Mỵ Châu.'),
    ('nha-hat-lon-ha-noi',
     'Hanoi Opera House, a French colonial landmark opened in 1911 and the stage of the 1945 August Revolution.',
     'Xây từ 1901 đến 1911, mô phỏng Opéra Garnier ở Paris, với khán phòng hình móng ngựa 900 chỗ. Tháng 8/1945, quảng trường trước nhà hát là nơi tập hợp của Cách mạng Tháng Tám.'),
    ('nha-tho-lon-ha-noi',
     'St. Joseph''s Cathedral, the neo-Gothic cathedral of Hanoi, inaugurated in 1887.',
     'Nhà thờ phong cách tân Gothic, khánh thành dịp Giáng sinh 1887 trên nền chùa Báo Thiên thời Lý. Hai tháp chuông cao 31 mét, gợi nhớ Nhà thờ Đức Bà Paris.'),
    ('lang-chu-tich-ho-chi-minh-quang-truong-ba-dinh',
     'Ho Chi Minh Mausoleum and Ba Đình Square, where President Hồ Chí Minh read the Declaration of Independence on 2 September 1945.',
     'Ngày 2/9/1945, Chủ tịch Hồ Chí Minh đọc Tuyên ngôn Độc lập tại Quảng trường Ba Đình. Lăng Chủ tịch xây từ năm 1973 đến 1975 và mở cửa ngày 2/9/1975.'),
    ('khu-di-tich-phu-chu-tich',
     'Presidential Palace relic site, with the stilt house where Hồ Chí Minh lived and worked from 1958 to 1969.',
     'Dinh thự do người Pháp xây giai đoạn 1901-1906 cho Toàn quyền Đông Dương. Từ 1958 đến 1969, Chủ tịch Hồ Chí Minh sống và làm việc trong ngôi nhà sàn giản dị bên ao cá.'),
    ('den-bach-ma',
     'Bạch Mã Temple, the eastern guardian of Thăng Long among the Four Sacred Temples, dedicated to the White Horse deity.',
     'Một trong Thăng Long Tứ Trấn, trấn giữ phía đông kinh thành và thờ thần Bạch Mã. Tương truyền ngựa trắng đã chỉ đường đắp thành cho vua Lý Thái Tổ năm 1010.'),
    ('chua-lang',
     'Láng Pagoda (Chiêu Thiền), a 12th-century temple dedicated to the monk Từ Đạo Hạnh.',
     'Chùa dựng từ thế kỷ 12 thời vua Lý Anh Tông để thờ thiền sư Từ Đạo Hạnh. Đã nhiều lần trùng tu, nổi bật là thế kỷ 17, với chính điện có các bộ vì gỗ chạm khắc.')
) AS v(slug, old_summary, new_summary)
WHERE d.slug = v.slug
  AND d.summary = v.old_summary;

-- --------------------------------------------- 3. polluted test destinations ----
UPDATE destinations
SET status = 'DRAFT', is_featured = FALSE, updated_at = now()
WHERE slug LIKE 'cmc-%'
  AND name = 'Chùa Một Cột'
  AND (status <> 'DRAFT' OR is_featured);
