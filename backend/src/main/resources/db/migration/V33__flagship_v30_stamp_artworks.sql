-- =============================================================================
-- V32 â€” Attach the 10 remaining V30 flagship landmark Figma stamp artworks
--       so all 37 stamps across Há»“ HoÃ n Kiáº¿m (13), VÄƒn Miáº¿u (13), and HoÃ ng thÃ nh (11)
--       have bundled artwork in static/media/stamps/*.png.
-- =============================================================================

UPDATE stamps s
   SET icon_asset_url = v.url
  FROM (VALUES
    -- VÄƒn Miáº¿u - Quá»‘c Tá»­ GiÃ¡m (1 V30 landmark)
    (CAST('0193b6a0-0001-7000-8000-00000100000c' AS uuid), '/media/stamps/ho_van_phuong_dinh.png'),

    -- HoÃ ng thÃ nh ThÄƒng Long (2 V30 landmarks)
    (CAST('0193b6a0-0001-7000-8000-000002000009' AS uuid), '/media/stamps/lau_chuong_hoang_thanh.png'),
    (CAST('0193b6a0-0001-7000-8000-00000200000a' AS uuid), '/media/stamps/lau_trong_hoang_thanh.png'),

    -- Há»“ HoÃ n Kiáº¿m (7 V30 landmarks)
    (CAST('0193b6a0-0001-7000-8000-000003000006' AS uuid), '/media/stamps/buu_dien_ha_noi.png'),
    (CAST('0193b6a0-0001-7000-8000-000003000007' AS uuid), '/media/stamps/kem_trang_tien.png'),
    (CAST('0193b6a0-0001-7000-8000-000003000008' AS uuid), '/media/stamps/nha_hat_mua_roi_nuoc.png'),
    (CAST('0193b6a0-0001-7000-8000-000003000009' AS uuid), '/media/stamps/tuong_dai_cam_tu_quan.png'),
    (CAST('0193b6a0-0001-7000-8000-00000300000a' AS uuid), '/media/stamps/tuong_dai_ly_thai_to.png'),
    (CAST('0193b6a0-0001-7000-8000-00000300000b' AS uuid), '/media/stamps/den_vua_le.png'),
    (CAST('0193b6a0-0001-7000-8000-00000300000c' AS uuid), '/media/stamps/den_ba_kieu.png')
  ) AS v(landmark_id, url)
 WHERE s.landmark_id = v.landmark_id;
