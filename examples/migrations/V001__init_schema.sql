-- Initial core schema for schemabook example workspace
CREATE TABLE IF NOT EXISTS organizations (
    id BIGINT PRIMARY KEY,
    slug VARCHAR(64) NOT NULL UNIQUE,
    name VARCHAR(255) NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
