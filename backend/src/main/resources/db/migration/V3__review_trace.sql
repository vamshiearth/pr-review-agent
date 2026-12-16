-- Pre-migration reviews have unknown per-file coverage. Leave those traces NULL.
ALTER TABLE review_jobs ADD COLUMN trace JSONB;
CREATE INDEX IF NOT EXISTS idx_repo_chunks_repository ON repo_chunks(repository_id);
