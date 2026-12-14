-- Тестовый набор данных PriceTracker

INSERT INTO users (id, email, password_hash) OVERRIDING SYSTEM VALUE
VALUES (1001, 'alice@test.ru', '$2a$10$UwAYQiM7q5w.x1aIIEPDGuCWdSqJNDHv2.rUmkh9820P8D0czXFUO'),
       (1002, 'bob@test.ru',   '$2a$10$UwAYQiM7q5w.x1aIIEPDGuCWdSqJNDHv2.rUmkh9820P8D0czXFUO');

INSERT INTO links (id, marketplace_id, url) OVERRIDING SYSTEM VALUE
VALUES (2001, (SELECT id FROM marketplaces WHERE code = 'ozon'), 'https://ozon.ru/product/naushniki-2001/'),
       (2002, (SELECT id FROM marketplaces WHERE code = 'ym'),   'https://market.yandex.ru/product/naushniki/2002'),
       (2003, (SELECT id FROM marketplaces WHERE code = 'wb'),   'https://wildberries.ru/catalog/2003/detail.aspx');

INSERT INTO products (id, user_id, name, target_price, status) OVERRIDING SYSTEM VALUE
VALUES (3001, 1001, 'Наушники',          27000, 'active'),
       (3002, 1001, 'Чайник',             3000, 'paused'),
       (3003, 1002, 'Наушники для бега', 25000, 'active');

INSERT INTO product_links (product_id, link_id)
VALUES (3001, 2001),
       (3001, 2002),
       (3002, 2003),
       (3003, 2002);

-- История цен за последние двое суток, по порядку времени
INSERT INTO price_history (link_id, captured_at, price)
SELECT link_id, now() - make_interval(hours => hours_ago), price
FROM (VALUES (2001, 50, 31000), (2002, 50, 29900),
             (2001, 26, 30500), (2002, 26, 29500), (2003, 26, 3500),
             (2001,  2, 30000), (2002,  2, 29000)) AS v (link_id, hours_ago, price)
ORDER BY hours_ago DESC, link_id;

-- Задачи последнего сбора цен
INSERT INTO parse_jobs (link_id, scheduled_at, status, attempts, locked_at, error)
VALUES (2001, date_trunc('hour', now()) - INTERVAL '2 hours', 'done',   0, now() - INTERVAL '2 hours', NULL),
       (2002, date_trunc('hour', now()) - INTERVAL '2 hours', 'done',   0, now() - INTERVAL '2 hours', NULL),
       (2003, date_trunc('hour', now()) - INTERVAL '2 hours', 'failed', 3, now() - INTERVAL '2 hours',
        'Сайт ответил кодом 403');

-- Письмо, отправленное Алисе вчера
INSERT INTO notifications (product_id, link_id, price, status, created_at, sent_at)
VALUES (3001, 2001, 26800, 'sent', now() - INTERVAL '1 day', now() - INTERVAL '1 day');
