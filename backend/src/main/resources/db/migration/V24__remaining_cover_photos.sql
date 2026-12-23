INSERT INTO reference_images (id, destination_id, asset_url, caption, image_role)
SELECT gen_random_uuid(), d.id, 'https://upload.wikimedia.org/wikipedia/commons/9/90/One_Pillar_Pagoda_Hanoi.jpg?utm_source=vi.wikipedia.org&utm_campaign=api&utm_content=thumbnail_unscaled', 'Ảnh: Wikimedia Commons, File:One Pillar Pagoda Hanoi.jpg', 'COVER'
FROM destinations d
WHERE d.slug = 'chua-mot-cot'
  AND NOT EXISTS (SELECT 1 FROM reference_images r WHERE r.destination_id = d.id AND r.image_role = 'COVER');

INSERT INTO reference_images (id, destination_id, asset_url, caption, image_role)
SELECT gen_random_uuid(), d.id, 'https://thumb.wikimedia.org/wikipedia/commons/thumb/6/67/Hanoi_-_Quan-Thanh-Tempel_0001.JPG/960px-Hanoi_-_Quan-Thanh-Tempel_0001.JPG?utm_source=vi.wikipedia.org&utm_campaign=api&utm_content=thumbnail', 'Ảnh: Wikimedia Commons, File:Hanoi - Quan-Thanh-Tempel 0001.JPG', 'COVER'
FROM destinations d
WHERE d.slug = 'den-quan-thanh'
  AND NOT EXISTS (SELECT 1 FROM reference_images r WHERE r.destination_id = d.id AND r.image_role = 'COVER');

INSERT INTO reference_images (id, destination_id, asset_url, caption, image_role)
SELECT gen_random_uuid(), d.id, 'https://thumb.wikimedia.org/wikipedia/commons/thumb/0/00/Ho%E1%BA%A3_L%C3%B2.jpg/960px-Ho%E1%BA%A3_L%C3%B2.jpg?utm_source=vi.wikipedia.org&utm_campaign=api&utm_content=thumbnail', 'Ảnh: Wikimedia Commons, File:Hoả Lò.jpg', 'COVER'
FROM destinations d
WHERE d.slug = 'nha-tu-hoa-lo'
  AND NOT EXISTS (SELECT 1 FROM reference_images r WHERE r.destination_id = d.id AND r.image_role = 'COVER');

INSERT INTO reference_images (id, destination_id, asset_url, caption, image_role)
SELECT gen_random_uuid(), d.id, 'https://thumb.wikimedia.org/wikipedia/commons/thumb/e/ea/Hanoi_sjc.jpg/960px-Hanoi_sjc.jpg?utm_source=vi.wikipedia.org&utm_campaign=api&utm_content=thumbnail', 'Ảnh: Wikimedia Commons, File:Hanoi sjc.jpg', 'COVER'
FROM destinations d
WHERE d.slug = 'nha-tho-lon-ha-noi'
  AND NOT EXISTS (SELECT 1 FROM reference_images r WHERE r.destination_id = d.id AND r.image_role = 'COVER');

INSERT INTO reference_images (id, destination_id, asset_url, caption, image_role)
SELECT gen_random_uuid(), d.id, 'https://thumb.wikimedia.org/wikipedia/commons/thumb/4/44/Hanoi%2C_Vietnam_%2812036443176%29.jpg/960px-Hanoi%2C_Vietnam_%2812036443176%29.jpg?utm_source=vi.wikipedia.org&utm_campaign=api&utm_content=thumbnail', 'Ảnh: Wikimedia Commons, File:Hanoi, Vietnam (12036443176).jpg', 'COVER'
FROM destinations d
WHERE d.slug = 'o-quan-chuong'
  AND NOT EXISTS (SELECT 1 FROM reference_images r WHERE r.destination_id = d.id AND r.image_role = 'COVER');

INSERT INTO reference_images (id, destination_id, asset_url, caption, image_role)
SELECT gen_random_uuid(), d.id, 'https://thumb.wikimedia.org/wikipedia/commons/thumb/6/62/An_Duong_Vuong_Temple_Gate_Co_Loa.jpg/960px-An_Duong_Vuong_Temple_Gate_Co_Loa.jpg?utm_source=vi.wikipedia.org&utm_campaign=api&utm_content=thumbnail', 'Ảnh: Wikimedia Commons, File:An Duong Vuong Temple Gate Co Loa.jpg', 'COVER'
FROM destinations d
WHERE d.slug = 'thanh-co-loa'
  AND NOT EXISTS (SELECT 1 FROM reference_images r WHERE r.destination_id = d.id AND r.image_role = 'COVER');

INSERT INTO reference_images (id, destination_id, asset_url, caption, image_role)
SELECT gen_random_uuid(), d.id, 'https://thumb.wikimedia.org/wikipedia/commons/thumb/f/f8/Presidential_Palace%2C_Hanoi_1.jpg/960px-Presidential_Palace%2C_Hanoi_1.jpg?utm_source=vi.wikipedia.org&utm_campaign=api&utm_content=thumbnail', 'Ảnh: Wikimedia Commons, File:Presidential Palace, Hanoi 1.jpg', 'COVER'
FROM destinations d
WHERE d.slug = 'khu-di-tich-phu-chu-tich'
  AND NOT EXISTS (SELECT 1 FROM reference_images r WHERE r.destination_id = d.id AND r.image_role = 'COVER');

INSERT INTO reference_images (id, destination_id, asset_url, caption, image_role)
SELECT gen_random_uuid(), d.id, 'https://upload.wikimedia.org/wikipedia/commons/5/54/Den_Bach_Ma.jpg?utm_source=vi.wikipedia.org&utm_campaign=api&utm_content=thumbnail_unscaled', 'Ảnh: Wikimedia Commons, File:Den Bach Ma.jpg', 'COVER'
FROM destinations d
WHERE d.slug = 'den-bach-ma'
  AND NOT EXISTS (SELECT 1 FROM reference_images r WHERE r.destination_id = d.id AND r.image_role = 'COVER');

INSERT INTO reference_images (id, destination_id, asset_url, caption, image_role)
SELECT gen_random_uuid(), d.id, 'https://thumb.wikimedia.org/wikipedia/commons/thumb/9/94/C%E1%BB%95ng_ch%C3%B9a_L%C3%A1ng%2C_H%C3%A0_N%E1%BB%99i_002.JPG/960px-C%E1%BB%95ng_ch%C3%B9a_L%C3%A1ng%2C_H%C3%A0_N%E1%BB%99i_002.JPG?utm_source=vi.wikipedia.org&utm_campaign=api&utm_content=thumbnail', 'Ảnh: Wikimedia Commons, File:Cổng chùa Láng, Hà Nội 002.JPG', 'COVER'
FROM destinations d
WHERE d.slug = 'chua-lang'
  AND NOT EXISTS (SELECT 1 FROM reference_images r WHERE r.destination_id = d.id AND r.image_role = 'COVER');
