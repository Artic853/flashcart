-- FlashCart schema: single Postgres instance, one table-set per service.
-- In production each service would own a separate database; a shared instance
-- keeps the local footprint small while services still never touch each
-- other's tables directly.

CREATE TABLE products (
    id BIGSERIAL PRIMARY KEY,
    name VARCHAR(255) NOT NULL,
    description TEXT,
    price DECIMAL(10,2) NOT NULL,
    category VARCHAR(100),
    created_at TIMESTAMP DEFAULT NOW()
);
CREATE INDEX idx_products_category ON products(category);
CREATE INDEX idx_products_search ON products
    USING gin(to_tsvector('english', name || ' ' || coalesce(description, '')));

CREATE TABLE inventory (
    product_id BIGINT PRIMARY KEY REFERENCES products(id),
    quantity INT NOT NULL DEFAULT 0,
    reserved INT NOT NULL DEFAULT 0,
    version BIGINT DEFAULT 0
);

CREATE TABLE reservations (
    id BIGSERIAL PRIMARY KEY,
    product_id BIGINT NOT NULL,
    order_id VARCHAR(36) NOT NULL,
    quantity INT NOT NULL,
    expires_at TIMESTAMP NOT NULL,
    created_at TIMESTAMP DEFAULT NOW()
);
CREATE INDEX idx_reservations_order ON reservations(order_id);
CREATE INDEX idx_reservations_expiry ON reservations(expires_at);

CREATE TABLE orders (
    id VARCHAR(36) PRIMARY KEY,
    user_id BIGINT NOT NULL,
    status VARCHAR(20) NOT NULL,
    total_amount DECIMAL(10,2) NOT NULL,
    created_at TIMESTAMP DEFAULT NOW(),
    updated_at TIMESTAMP DEFAULT NOW()
);

CREATE TABLE order_items (
    id BIGSERIAL PRIMARY KEY,
    order_id VARCHAR(36) REFERENCES orders(id),
    product_id BIGINT NOT NULL,
    quantity INT NOT NULL,
    price DECIMAL(10,2) NOT NULL
);
CREATE INDEX idx_order_items_order ON order_items(order_id);

CREATE TABLE payments (
    id VARCHAR(36) PRIMARY KEY,
    order_id VARCHAR(36) NOT NULL,
    amount DECIMAL(10,2) NOT NULL,
    status VARCHAR(20) NOT NULL,
    idempotency_key VARCHAR(255) UNIQUE NOT NULL,
    created_at TIMESTAMP DEFAULT NOW()
);
CREATE INDEX idx_payments_order ON payments(order_id);

-- Seed data so the system is usable immediately after `docker-compose up`.
INSERT INTO products (name, description, price, category) VALUES
    ('iPhone 16', 'Apple iPhone 16, 128GB, A18 chip', 79900.00, 'Electronics'),
    ('Galaxy S25', 'Samsung Galaxy S25, 256GB, Snapdragon 8 Gen 4', 74999.00, 'Electronics'),
    ('MacBook Air M3', 'Apple MacBook Air 13-inch, M3, 16GB RAM', 114900.00, 'Computers'),
    ('AirPods Pro 2', 'Apple AirPods Pro 2nd gen with USB-C', 24900.00, 'Audio'),
    ('PlayStation 5', 'Sony PS5 console, disc edition', 54990.00, 'Gaming');

INSERT INTO inventory (product_id, quantity, reserved) VALUES
    (1, 100, 0), (2, 100, 0), (3, 50, 0), (4, 200, 0), (5, 30, 0);
