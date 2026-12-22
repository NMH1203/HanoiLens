-- Home (Explore) lists the featured heritage sites first. Feature exactly the ten core Hanoi sites
-- from the V9 seed so the home screen shows ten. Safe to re-run: only touches V9 slugs, keeps other rows.
UPDATE destinations
SET is_featured = TRUE
WHERE slug IN ('van-mieu-quoc-tu-giam', 'hoang-thanh-thang-long', 'ho-hoan-kiem-den-ngoc-son', 'chua-mot-cot',
               'chua-tran-quoc', 'den-quan-thanh', 'nha-tu-hoa-lo', 'nha-hat-lon-ha-noi', 'nha-tho-lon-ha-noi',
               'lang-chu-tich-ho-chi-minh-quang-truong-ba-dinh');
