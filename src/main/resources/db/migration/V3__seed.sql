-- Demo catalogs for an empty PostgreSQL / H2 database.
-- Expiry dates are not stored here: DemoDataSeeder writes batches from RestaurantClock.

CREATE TABLE app_seed_marker (
    name VARCHAR(64) NOT NULL,
    seeded_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_app_seed_marker PRIMARY KEY (name)
);

INSERT INTO supplier (name, active) VALUES ('ООО Мясоторг', TRUE);
INSERT INTO supplier (name, active) VALUES ('ООО Хлебснаб', TRUE);
INSERT INTO supplier (name, active) VALUES ('ООО Овощная база', TRUE);

INSERT INTO product (sku, name, unit, critical_threshold) VALUES ('BEEF', 'Говядина', 'KG', 5.000);
INSERT INTO product (sku, name, unit, critical_threshold) VALUES ('BUN', 'Булочка', 'PCS', 20.000);
INSERT INTO product (sku, name, unit, critical_threshold) VALUES ('CHEESE', 'Сыр', 'KG', 2.000);
INSERT INTO product (sku, name, unit, critical_threshold) VALUES ('POTATO', 'Картофель', 'KG', 8.000);
INSERT INTO product (sku, name, unit, critical_threshold) VALUES ('OIL', 'Масло', 'L', 3.000);

INSERT INTO stock_item (product_id, version)
SELECT id, 1 FROM product ORDER BY id;

INSERT INTO menu_dish (name, price, active) VALUES ('Бургер классический', 350.00, TRUE);
INSERT INTO menu_dish (name, price, active) VALUES ('Чизбургер', 390.00, TRUE);
INSERT INTO menu_dish (name, price, active) VALUES ('Картофель фри', 150.00, TRUE);
