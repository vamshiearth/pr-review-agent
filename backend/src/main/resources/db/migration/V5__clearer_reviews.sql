-- Who found it, whether it is new, and whether the author has dealt with it.
ALTER TABLE findings ADD COLUMN engine VARCHAR(10);
ALTER TABLE findings ADD COLUMN fingerprint VARCHAR(64);
ALTER TABLE findings ADD COLUMN carried BOOLEAN NOT NULL DEFAULT FALSE;

ALTER TABLE pull_requests ADD COLUMN state VARCHAR(20) NOT NULL DEFAULT 'OPEN';

ALTER TABLE repositories ADD COLUMN is_private BOOLEAN NOT NULL DEFAULT FALSE;
-- Nobody is shown a repository before GitHub has said that it is public. The server asks a minute after it starts.
UPDATE repositories SET is_private = TRUE;
ALTER TABLE repositories ADD COLUMN config_text VARCHAR(10000);
ALTER TABLE repositories ADD COLUMN indexed_at TIMESTAMP;

ALTER TABLE installations ADD COLUMN installed_by VARCHAR(255);
ALTER TABLE installations ADD COLUMN removed_at TIMESTAMP;

-- Two numbers from the trace, so lists do not have to load it.
ALTER TABLE review_jobs ADD COLUMN files INT;
ALTER TABLE review_jobs ADD COLUMN ai_files INT;
UPDATE review_jobs SET
  files = jsonb_array_length(trace -> 'files'),
  ai_files = (SELECT count(*) FROM jsonb_array_elements(trace -> 'files') file WHERE file ->> 'engine' = 'LLM')
WHERE jsonb_typeof(trace -> 'files') = 'array';

-- A review that a newer push made pointless did not fail.
UPDATE review_jobs SET status = 'REPLACED', error_message = NULL
WHERE status = 'FAILED' AND error_message = 'Interrupted, then replaced by a newer commit';
-- The first version stored what the other side had answered, word for word.
UPDATE review_jobs SET error_message = 'Failed in an early version, before reasons were kept'
WHERE status = 'FAILED' AND trace IS NULL AND error_message LIKE '%: %';

-- A session per browser instead of one per person, stored as a hash, and with an end.
CREATE TABLE user_sessions (
  token_hash VARCHAR(64) PRIMARY KEY,
  user_id BIGINT NOT NULL REFERENCES app_users(id),
  created_at TIMESTAMP NOT NULL, expires_at TIMESTAMP NOT NULL);
INSERT INTO user_sessions (token_hash, user_id, created_at, expires_at)
SELECT encode(sha256(convert_to(session_token, 'UTF8')), 'hex'), id, now(), now() + INTERVAL '30 days'
FROM app_users WHERE session_token IS NOT NULL;
ALTER TABLE app_users DROP COLUMN session_token;

CREATE INDEX idx_review_jobs_pull_request ON review_jobs(pull_request_id, id);
CREATE INDEX idx_findings_review_job ON findings(review_job_id);
CREATE INDEX idx_repositories_installation ON repositories(installation_id);
CREATE INDEX idx_user_sessions_user ON user_sessions(user_id);
