-- Deliberately skips V002 and contains destructive DDL / unguarded DML for lint demos
DROP TABLE legacy_accounts;
ALTER TABLE accounts DROP COLUMN old_code;
ALTER TABLE accounts ADD COLUMN tenant_id BIGINT NOT NULL;
TRUNCATE TABLE session_events;
DELETE FROM accounts;
UPDATE accounts SET status = 'archived';
