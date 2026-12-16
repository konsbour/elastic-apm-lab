-- Runs once, when the PostgreSQL volume is created
CREATE TABLE stock (
    sku       TEXT PRIMARY KEY,
    name      TEXT NOT NULL,
    available INTEGER NOT NULL CHECK (available >= 0)
);

INSERT INTO stock (sku, name, available) VALUES
    ('SKU-1001', 'Wireless mouse',       1000000),
    ('SKU-1002', 'Mechanical keyboard',  1000000),
    ('SKU-1003', 'USB-C hub',            1000000),
    ('SKU-0000', 'Discontinued item',    0);
