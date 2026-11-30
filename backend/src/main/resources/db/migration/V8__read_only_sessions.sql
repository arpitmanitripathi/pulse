-- Sessions started with "Try the demo" are read-only. The flag lives on the refresh token, so a refreshed session
-- stays read-only, while the demo account's owner can still log in with the password and edit it.
ALTER TABLE refresh_tokens ADD COLUMN read_only boolean NOT NULL DEFAULT false;
