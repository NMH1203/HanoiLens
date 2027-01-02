-- Rename destination "Hồ Hoàn Kiếm - Đền Ngọc Sơn" -> "Hồ Hoàn Kiếm" and update its cover photo
-- to a verified Hoan Kiem Lake / Turtle Tower (Tháp Rùa) photo from Wikimedia Commons.

UPDATE destinations
SET name = 'Hồ Hoàn Kiếm',
    updated_at = now()
WHERE slug = 'ho-hoan-kiem-den-ngoc-son';

UPDATE reference_images r
SET asset_url = 'https://thumb.wikimedia.org/wikipedia/commons/thumb/8/81/Hoan_Kiem_10082026.jpg/960px-Hoan_Kiem_10082026.jpg?utm_source=vi.wikipedia.org&utm_campaign=api&utm_content=thumbnail',
    caption = 'Ảnh: Wikimedia Commons, File:Hoan Kiem 10082026.jpg'
FROM destinations d
WHERE r.destination_id = d.id
  AND d.slug = 'ho-hoan-kiem-den-ngoc-son'
  AND r.image_role = 'COVER';
