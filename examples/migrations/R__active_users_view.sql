-- Repeatable view for active organization members
CREATE OR REPLACE VIEW active_users AS
SELECT id, organization_id, email
FROM users
WHERE active = TRUE;
