-- =============================================================================
-- V31 — Attach the 27 Figma-designed circular Hanoi stamp artworks to `stamps.icon_asset_url`
--       Served from bundled static resources at static/media/stamps/*.png (supported by StampArtworkLoader).
-- =============================================================================

-- 3 Heritage stamps
UPDATE stamps s
   SET icon_asset_url = v.url
  FROM (VALUES
    ('ho-hoan-kiem-den-ngoc-son', '/media/stamps/ho_hoan_kiem_heritage.png'),
    ('van-mieu-quoc-tu-giam',     '/media/stamps/van_mieu_heritage.png'),
    ('hoang-thanh-thang-long',    '/media/stamps/hoang_thanh_heritage.png')
  ) AS v(slug, url)
  JOIN destinations d ON d.slug = v.slug
 WHERE s.destination_id = d.id
   AND s.kind = 'HERITAGE';

-- 24 Landmark stamps
UPDATE stamps s
   SET icon_asset_url = v.url
  FROM (VALUES
    -- Hồ Hoàn Kiếm (5 landmarks)
    (CAST('0193b6a0-0001-7000-8000-000003000001' AS uuid), '/media/stamps/thap_but.png'),
    (CAST('0193b6a0-0001-7000-8000-000003000002' AS uuid), '/media/stamps/cau_the_huc.png'),
    (CAST('0193b6a0-0001-7000-8000-000003000003' AS uuid), '/media/stamps/den_ngoc_son.png'),
    (CAST('0193b6a0-0001-7000-8000-000003000004' AS uuid), '/media/stamps/thap_rua.png'),
    (CAST('0193b6a0-0001-7000-8000-000003000005' AS uuid), '/media/stamps/thap_hoa_phong.png'),

    -- Văn Miếu - Quốc Tử Giám (11 landmarks)
    (CAST('0193b6a0-0001-7000-8000-000001000001' AS uuid), '/media/stamps/van_mieu_mon.png'),
    (CAST('0193b6a0-0001-7000-8000-000001000002' AS uuid), '/media/stamps/dai_trung_mon.png'),
    (CAST('0193b6a0-0001-7000-8000-000001000003' AS uuid), '/media/stamps/khue_van_cac.png'),
    (CAST('0193b6a0-0001-7000-8000-000001000004' AS uuid), '/media/stamps/thien_quang_tinh.png'),
    (CAST('0193b6a0-0001-7000-8000-000001000005' AS uuid), '/media/stamps/bia_tien_si.png'),
    (CAST('0193b6a0-0001-7000-8000-000001000006' AS uuid), '/media/stamps/dai_thanh_mon.png'),
    (CAST('0193b6a0-0001-7000-8000-000001000007' AS uuid), '/media/stamps/dai_bai_duong.png'),
    (CAST('0193b6a0-0001-7000-8000-000001000008' AS uuid), '/media/stamps/nha_thai_hoc.png'),
    (CAST('0193b6a0-0001-7000-8000-000001000009' AS uuid), '/media/stamps/thai_hoc_mon.png'),
    (CAST('0193b6a0-0001-7000-8000-00000100000a' AS uuid), '/media/stamps/lau_chuong_van_mieu.png'),
    (CAST('0193b6a0-0001-7000-8000-00000100000b' AS uuid), '/media/stamps/lau_trong_van_mieu.png'),

    -- Hoàng thành Thăng Long (8 landmarks)
    (CAST('0193b6a0-0001-7000-8000-000002000001' AS uuid), '/media/stamps/cot_co_ha_noi.png'),
    (CAST('0193b6a0-0001-7000-8000-000002000002' AS uuid), '/media/stamps/doan_mon.png'),
    (CAST('0193b6a0-0001-7000-8000-000002000003' AS uuid), '/media/stamps/dien_kinh_thien.png'),
    (CAST('0193b6a0-0001-7000-8000-000002000004' AS uuid), '/media/stamps/nha_va_ham_d67.png'),
    (CAST('0193b6a0-0001-7000-8000-000002000005' AS uuid), '/media/stamps/hau_lau.png'),
    (CAST('0193b6a0-0001-7000-8000-000002000006' AS uuid), '/media/stamps/bac_mon.png'),
    (CAST('0193b6a0-0001-7000-8000-000002000007' AS uuid), '/media/stamps/khu_khao_co_18_hoang_dieu.png'),
    (CAST('0193b6a0-0001-7000-8000-000002000008' AS uuid), '/media/stamps/ham_cuc_co_yeu.png')
  ) AS v(landmark_id, url)
 WHERE s.landmark_id = v.landmark_id;
