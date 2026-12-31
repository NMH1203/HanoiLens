-- V32: Align landmark coordinates and geofence boundaries for the 3 flagship Hanoi heritage sites
-- with exact OpenStreetMap positions so on-site map pins (P19) match OSM map tiles accurately.

-- 1. Expand destination boundaries/radii where needed so all true OSM landmark positions lie inside
--    boundary_geom (ST_Covers) and every polygon vertex lies inside the CIRCLE geofence (ST_DWithin).

-- Văn Miếu - Quốc Tử Giám: keep documented center (21.028511, 105.835536) and radius 250 m;
-- shape polygon to cover both Hồ Văn (south) and Lầu Chuông / Lầu Trống (northeast) within 250 m.
UPDATE destinations
SET boundary_geom = ST_GeomFromText(
        'POLYGON((105.8348 21.0266, 105.8358 21.0266, 105.8368 21.0284, 105.8368 21.0302, 105.8354 21.0303, 105.8348 21.0285, 105.8348 21.0266))',
        4326)
WHERE id = '0193b6a0-0000-7000-8000-000000000001';

-- Hoàng thành Thăng Long: cover Cột cờ Hà Nội (south), Cửa Bắc / Bắc Môn (north), and 18 Hoàng Diệu (west).
UPDATE destinations
SET center_lat = 21.036500,
    center_lng = 105.840000,
    radius_m = 560,
    boundary_geom = ST_GeomFromText(
        'MULTIPOLYGON(((105.8388 21.0322, 105.8422 21.0322, 105.8422 21.0409, 105.8388 21.0409, 105.8388 21.0322)),((105.8372 21.0340, 105.8387 21.0340, 105.8387 21.0384, 105.8372 21.0384, 105.8372 21.0340)))',
        4326)
WHERE id = '0193b6a0-0000-7000-8000-000000000002';

-- Hồ Hoàn Kiếm: cover the lake perimeter plus Đền Bà Kiệu, Tượng đài Cảm tử quân, Nhà hát Múa rối nước,
-- Tượng đài Lý Thái Tổ, Bưu điện Hà Nội, and Kem Tràng Tiền at their real OSM positions.
UPDATE destinations
SET center_lat = 21.028300,
    center_lng = 105.852800,
    radius_m = 490,
    boundary_geom = ST_GeomFromText(
        'POLYGON((105.8515 21.0320, 105.8539 21.0320, 105.8548 21.0308, 105.8551 21.0273, 105.8551 21.0247, 105.8532 21.0244, 105.8514 21.0248, 105.8506 21.0265, 105.8506 21.0295, 105.8515 21.0320))',
        4326)
WHERE id = '0193b6a0-0000-7000-8000-000000000003';

-- 2. Văn Miếu - Quốc Tử Giám landmarks (exact OpenStreetMap coordinates)
UPDATE landmarks SET location_geom = ST_SetSRID(ST_MakePoint(105.835516, 21.027647), 4326) WHERE id = '0193b6a0-0001-7000-8000-000001000001'; -- Văn Miếu Môn
UPDATE landmarks SET location_geom = ST_SetSRID(ST_MakePoint(105.835741, 21.028175), 4326) WHERE id = '0193b6a0-0001-7000-8000-000001000002'; -- Đại Trung Môn
UPDATE landmarks SET location_geom = ST_SetSRID(ST_MakePoint(105.835889, 21.028583), 4326) WHERE id = '0193b6a0-0001-7000-8000-000001000003'; -- Khuê Văn Các
UPDATE landmarks SET location_geom = ST_SetSRID(ST_MakePoint(105.835968, 21.028757), 4326) WHERE id = '0193b6a0-0001-7000-8000-000001000004'; -- Thiên Quang Tỉnh
UPDATE landmarks SET location_geom = ST_SetSRID(ST_MakePoint(105.835740, 21.028810), 4326) WHERE id = '0193b6a0-0001-7000-8000-000001000005'; -- Bia Tiến sĩ
UPDATE landmarks SET location_geom = ST_SetSRID(ST_MakePoint(105.836039, 21.028988), 4326) WHERE id = '0193b6a0-0001-7000-8000-000001000006'; -- Đại Thành Môn
UPDATE landmarks SET location_geom = ST_SetSRID(ST_MakePoint(105.836166, 21.029291), 4326) WHERE id = '0193b6a0-0001-7000-8000-000001000007'; -- Đại Bái Đường
UPDATE landmarks SET location_geom = ST_SetSRID(ST_MakePoint(105.836340, 21.029760), 4326) WHERE id = '0193b6a0-0001-7000-8000-000001000008'; -- Nhà Thái Học
UPDATE landmarks SET location_geom = ST_SetSRID(ST_MakePoint(105.836256, 21.029515), 4326) WHERE id = '0193b6a0-0001-7000-8000-000001000009'; -- Thái Học Môn
UPDATE landmarks SET location_geom = ST_SetSRID(ST_MakePoint(105.836188, 21.030044), 4326) WHERE id = '0193b6a0-0001-7000-8000-00000100000a'; -- Lầu Chuông Văn Miếu
UPDATE landmarks SET location_geom = ST_SetSRID(ST_MakePoint(105.836643, 21.029889), 4326) WHERE id = '0193b6a0-0001-7000-8000-00000100000b'; -- Lầu Trống Văn Miếu
UPDATE landmarks SET location_geom = ST_SetSRID(ST_MakePoint(105.835144, 21.026766), 4326) WHERE id = '0193b6a0-0001-7000-8000-00000100000c'; -- Hồ Văn - Phương Đình

-- 3. Hoàng thành Thăng Long landmarks (exact OpenStreetMap coordinates)
UPDATE landmarks SET location_geom = ST_SetSRID(ST_MakePoint(105.839826, 21.032591), 4326) WHERE id = '0193b6a0-0001-7000-8000-000002000001'; -- Cột cờ Hà Nội
UPDATE landmarks SET location_geom = ST_SetSRID(ST_MakePoint(105.840252, 21.035257), 4326) WHERE id = '0193b6a0-0001-7000-8000-000002000002'; -- Đoan Môn
UPDATE landmarks SET location_geom = ST_SetSRID(ST_MakePoint(105.840343, 21.036515), 4326) WHERE id = '0193b6a0-0001-7000-8000-000002000003'; -- Điện Kính Thiên
UPDATE landmarks SET location_geom = ST_SetSRID(ST_MakePoint(105.840482, 21.037323), 4326) WHERE id = '0193b6a0-0001-7000-8000-000002000004'; -- Nhà và hầm D67
UPDATE landmarks SET location_geom = ST_SetSRID(ST_MakePoint(105.840563, 21.038254), 4326) WHERE id = '0193b6a0-0001-7000-8000-000002000005'; -- Hậu Lâu
UPDATE landmarks SET location_geom = ST_SetSRID(ST_MakePoint(105.841032, 21.040555), 4326) WHERE id = '0193b6a0-0001-7000-8000-000002000006'; -- Bắc Môn
UPDATE landmarks SET location_geom = ST_SetSRID(ST_MakePoint(105.838230, 21.037557), 4326) WHERE id = '0193b6a0-0001-7000-8000-000002000007'; -- Khu khảo cổ 18 Hoàng Diệu
UPDATE landmarks SET location_geom = ST_SetSRID(ST_MakePoint(105.840050, 21.036880), 4326) WHERE id = '0193b6a0-0001-7000-8000-000002000008'; -- Hầm Cục Cơ yếu
UPDATE landmarks SET location_geom = ST_SetSRID(ST_MakePoint(105.840644, 21.036196), 4326) WHERE id = '0193b6a0-0001-7000-8000-000002000009'; -- Lầu Chuông Hoàng Thành
UPDATE landmarks SET location_geom = ST_SetSRID(ST_MakePoint(105.840040, 21.036240), 4326) WHERE id = '0193b6a0-0001-7000-8000-00000200000a'; -- Lầu Trống Hoàng Thành

-- 4. Hồ Hoàn Kiếm landmarks (exact OpenStreetMap coordinates)
UPDATE landmarks SET location_geom = ST_SetSRID(ST_MakePoint(105.853388, 21.030628), 4326) WHERE id = '0193b6a0-0001-7000-8000-000003000001'; -- Tháp Bút
UPDATE landmarks SET location_geom = ST_SetSRID(ST_MakePoint(105.852782, 21.030769), 4326) WHERE id = '0193b6a0-0001-7000-8000-000003000002'; -- Cầu Thê Húc
UPDATE landmarks SET location_geom = ST_SetSRID(ST_MakePoint(105.852376, 21.030730), 4326) WHERE id = '0193b6a0-0001-7000-8000-000003000003'; -- Đền Ngọc Sơn
UPDATE landmarks SET location_geom = ST_SetSRID(ST_MakePoint(105.852293, 21.027873), 4326) WHERE id = '0193b6a0-0001-7000-8000-000003000004'; -- Tháp Rùa
UPDATE landmarks SET location_geom = ST_SetSRID(ST_MakePoint(105.853313, 21.026336), 4326) WHERE id = '0193b6a0-0001-7000-8000-000003000005'; -- Tháp Hòa Phong
UPDATE landmarks SET location_geom = ST_SetSRID(ST_MakePoint(105.853726, 21.026506), 4326) WHERE id = '0193b6a0-0001-7000-8000-000003000006'; -- Bưu điện Hà Nội
UPDATE landmarks SET location_geom = ST_SetSRID(ST_MakePoint(105.854749, 21.024943), 4326) WHERE id = '0193b6a0-0001-7000-8000-000003000007'; -- Kem Tràng Tiền
UPDATE landmarks SET location_geom = ST_SetSRID(ST_MakePoint(105.853450, 21.031706), 4326) WHERE id = '0193b6a0-0001-7000-8000-000003000008'; -- Nhà hát Múa rối nước Thăng Long
UPDATE landmarks SET location_geom = ST_SetSRID(ST_MakePoint(105.853747, 21.031064), 4326) WHERE id = '0193b6a0-0001-7000-8000-000003000009'; -- Tượng đài Cảm tử quân
UPDATE landmarks SET location_geom = ST_SetSRID(ST_MakePoint(105.854501, 21.027489), 4326) WHERE id = '0193b6a0-0001-7000-8000-00000300000a'; -- Tượng đài Lý Thái Tổ
UPDATE landmarks SET location_geom = ST_SetSRID(ST_MakePoint(105.850958, 21.029055), 4326) WHERE id = '0193b6a0-0001-7000-8000-00000300000b'; -- Khu tưởng niệm Vua Lê Thái Tổ
UPDATE landmarks SET location_geom = ST_SetSRID(ST_MakePoint(105.853457, 21.031107), 4326) WHERE id = '0193b6a0-0001-7000-8000-00000300000c'; -- Đền Bà Kiệu
