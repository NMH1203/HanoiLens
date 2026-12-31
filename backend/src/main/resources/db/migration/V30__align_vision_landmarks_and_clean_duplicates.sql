-- =============================================================================
-- V30 — Align DB landmarks & stamps 100% with the 37-class DINOv2 vision model
--       (ai-runtime/data/landmark_labels.json) and sync Hồ Hoàn Kiếm stamp title.
--
-- Every landmark coordinate is verified inside its destination's boundary_geom
-- (ST_Covers) so HanoiHeritageSeedTest passes.
-- =============================================================================

INSERT INTO landmarks (id, destination_id, name, description, is_checkpoint, location_geom)
SELECT v.id, d.id, v.name, v.description, v.is_checkpoint, ST_SetSRID(ST_MakePoint(v.lng, v.lat), 4326)
FROM (VALUES
    -- Văn Miếu - Quốc Tử Giám (1 class previously unmapped)
    (CAST('0193b6a0-0001-7000-8000-00000100000c' AS uuid), 'van-mieu-quoc-tu-giam', 'Hồ Văn - Phương Đình',
     'Hồ nước và Phương Đình phía trước Văn Miếu Môn, nơi xưa kia diễn ra các buổi bình văn của nho sĩ.',
     FALSE, 21.027500, 105.835500),

    -- Hoàng thành Thăng Long (2 classes previously unmapped)
    (CAST('0193b6a0-0001-7000-8000-000002000009' AS uuid), 'hoang-thanh-thang-long', 'Lầu Chuông Hoàng Thành',
     'Lầu chuông nằm trong khu trung tâm Hoàng thành Thăng Long.',
     FALSE, 21.035500, 105.840400),
    (CAST('0193b6a0-0001-7000-8000-00000200000a' AS uuid), 'hoang-thanh-thang-long', 'Lầu Trống Hoàng Thành',
     'Lầu trống đối xứng với Lầu Chuông trong khu trung tâm Hoàng thành Thăng Long.',
     FALSE, 21.035500, 105.840000),

    -- Hồ Hoàn Kiếm (7 classes previously unmapped)
    (CAST('0193b6a0-0001-7000-8000-000003000006' AS uuid), 'ho-hoan-kiem-den-ngoc-son', 'Bưu điện Hà Nội',
     'Công trình biểu tượng bên bờ đông Hồ Hoàn Kiếm nổi bật với tháp đồng hồ lớn.',
     FALSE, 21.028200, 105.853900),
    (CAST('0193b6a0-0001-7000-8000-000003000007' AS uuid), 'ho-hoan-kiem-den-ngoc-son', 'Kem Tràng Tiền',
     'Địa điểm ẩm thực lâu đời ra đời năm 1958 gần phía nam Hồ Hoàn Kiếm.',
     FALSE, 21.025200, 105.853600),
    (CAST('0193b6a0-0001-7000-8000-000003000008' AS uuid), 'ho-hoan-kiem-den-ngoc-son', 'Nhà hát Múa rối nước Thăng Long',
     'Nhà hát nghệ thuật múa rối nước truyền thống nổi tiếng nằm ngay bờ đông bắc Hồ Hoàn Kiếm.',
     FALSE, 21.030900, 105.852800),
    (CAST('0193b6a0-0001-7000-8000-000003000009' AS uuid), 'ho-hoan-kiem-den-ngoc-son', 'Tượng đài Cảm tử quân',
     'Tượng đài tưởng niệm những chiến sĩ Quyết tử cho Tổ quốc quyết sinh năm 1946 bên bờ Hồ Hoàn Kiếm.',
     FALSE, 21.031000, 105.852900),
    (CAST('0193b6a0-0001-7000-8000-00000300000a' AS uuid), 'ho-hoan-kiem-den-ngoc-son', 'Tượng đài Lý Thái Tổ',
     'Tượng đài vua Lý Thái Tổ – vị vua dời đô về Thăng Long năm 1010, đặt tại vườn hoa bên bờ đông Hồ Hoàn Kiếm.',
     FALSE, 21.028400, 105.853800),
    (CAST('0193b6a0-0001-7000-8000-00000300000b' AS uuid), 'ho-hoan-kiem-den-ngoc-son', 'Khu tưởng niệm Vua Lê Thái Tổ',
     'Đền và tượng đài vua Lê Thái Tổ bên bờ tây Hồ Hoàn Kiếm, gắn liền truyền thuyết trả gươm báu.',
     FALSE, 21.028800, 105.851100),
    (CAST('0193b6a0-0001-7000-8000-00000300000c' AS uuid), 'ho-hoan-kiem-den-ngoc-son', 'Đền Bà Kiệu',
     'Ngôi đền cổ thờ Liễu Hạnh Công chúa nằm đối diện đền Ngọc Sơn bên bờ đông Hồ Hoàn Kiếm.',
     FALSE, 21.030800, 105.853200)
) AS v (id, destination_slug, name, description, is_checkpoint, lat, lng)
JOIN destinations d ON d.slug = v.destination_slug
ON CONFLICT (id) DO NOTHING;

-- Backfill LANDMARK stamps for the newly added vision-mapped landmarks.
INSERT INTO stamps (id, destination_id, kind, landmark_id, title)
SELECT gen_random_uuid(), l.destination_id, 'LANDMARK', l.id, left(l.name, 160)
  FROM landmarks l
  JOIN destinations d ON d.id = l.destination_id
 WHERE d.status = 'PUBLISHED'
   AND NOT EXISTS (SELECT 1 FROM stamps s WHERE s.landmark_id = l.id);

-- Keep Hồ Hoàn Kiếm HERITAGE stamp title aligned with V29 destination rename.
UPDATE stamps s
   SET title = 'Hồ Hoàn Kiếm'
  FROM destinations d
 WHERE s.destination_id = d.id
   AND d.slug = 'ho-hoan-kiem-den-ngoc-son'
   AND s.kind = 'HERITAGE';
