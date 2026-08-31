CREATE TABLE app_user (
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    username      VARCHAR(100) NOT NULL,
    password_hash VARCHAR(100) NOT NULL,
    role          VARCHAR(20)  NOT NULL,
    enabled       BOOLEAN      NOT NULL DEFAULT TRUE,
    created_on    DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_app_user_username UNIQUE (username)
);

CREATE TABLE refresh_token (
    id         BIGINT      NOT NULL AUTO_INCREMENT,
    token_hash VARCHAR(64) NOT NULL,
    user_id    BIGINT      NOT NULL,
    expires_at DATETIME(6) NOT NULL,
    revoked_at DATETIME(6) NULL,
    created_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_refresh_token_hash UNIQUE (token_hash),
    CONSTRAINT fk_refresh_token_user FOREIGN KEY (user_id) REFERENCES app_user (id) ON DELETE CASCADE
);

-- Every rotation and every logout looks tokens up by user, and the nightly
-- purge scans by expiry; both would otherwise be full table scans.
CREATE INDEX idx_refresh_token_user ON refresh_token (user_id);
CREATE INDEX idx_refresh_token_expires_at ON refresh_token (expires_at);

CREATE TABLE product (
    id           BIGINT       NOT NULL AUTO_INCREMENT,
    product_name VARCHAR(255) NOT NULL,
    created_by   VARCHAR(100) NOT NULL,
    created_on   DATETIME(6)  NOT NULL,
    modified_by  VARCHAR(100) NULL,
    modified_on  DATETIME(6)  NULL,
    PRIMARY KEY (id)
);

-- Serves the duplicate-name check on write and ordering by name on read.
-- A leading-wildcard LIKE ('%foo%') cannot use this index; if free-text search
-- becomes a hot path the next step is a FULLTEXT index on product_name.
CREATE INDEX idx_product_name ON product (product_name);

CREATE TABLE item (
    id         BIGINT NOT NULL AUTO_INCREMENT,
    product_id BIGINT NOT NULL,
    quantity   INT    NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_item_product FOREIGN KEY (product_id) REFERENCES product (id) ON DELETE CASCADE
);

-- GET /products/{id}/items filters on this column on every call.
CREATE INDEX idx_item_product ON item (product_id);
