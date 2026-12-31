-- user_sites was created without the columns every other table has for who
-- changed a row and when, so reading a user's sites always failed.
ALTER TABLE user_sites ADD COLUMN IF NOT EXISTS updated_at TIMESTAMP;
ALTER TABLE user_sites ADD COLUMN IF NOT EXISTS created_by VARCHAR(100);
ALTER TABLE user_sites ADD COLUMN IF NOT EXISTS updated_by VARCHAR(100);
