-- Cost data is deliberately independent from counting, requests, and dispatch.
-- Currency is KRW; prices are amounts per ingredient's immutable stock unit.
CREATE TABLE ingredient_price (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    ingredient_id BIGINT NOT NULL REFERENCES ingredient(id) ON DELETE RESTRICT,
    unit_price NUMERIC(18,4) NOT NULL CHECK(unit_price >= 0),
    recorded_by_user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
    recorded_at TIMESTAMP NOT NULL DEFAULT (CURRENT_TIMESTAMP AT TIME ZONE 'UTC')
);
CREATE INDEX idx_ingredient_price_latest ON ingredient_price(ingredient_id, recorded_at DESC, id DESC);
CREATE TABLE ingredient_purchase (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    request_key UUID NOT NULL UNIQUE,
    branch_id BIGINT NOT NULL REFERENCES branch(id) ON DELETE RESTRICT,
    ingredient_id BIGINT NOT NULL REFERENCES ingredient(id) ON DELETE RESTRICT,
    quantity NUMERIC(15,3) NOT NULL CHECK(quantity > 0),
    unit_price NUMERIC(18,4) NOT NULL CHECK(unit_price >= 0),
    purchased_on DATE NOT NULL,
    reference VARCHAR(120),
    recorded_by_user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
    recorded_at TIMESTAMP NOT NULL DEFAULT (CURRENT_TIMESTAMP AT TIME ZONE 'UTC'),
    voided_at TIMESTAMP,
    voided_by_user_id BIGINT REFERENCES users(id) ON DELETE RESTRICT,
    void_reason VARCHAR(250),
    CHECK ((voided_at IS NULL AND voided_by_user_id IS NULL AND void_reason IS NULL)
        OR (voided_at IS NOT NULL AND voided_by_user_id IS NOT NULL AND void_reason IS NOT NULL))
);
CREATE INDEX idx_ingredient_purchase_date_branch ON ingredient_purchase(purchased_on DESC, branch_id);
