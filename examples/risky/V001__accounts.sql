-- Deliberately clean starting migration
CREATE TABLE IF NOT EXISTS accounts (
    id BIGINT PRIMARY KEY,
    status VARCHAR(32) NOT NULL DEFAULT 'active'
);
