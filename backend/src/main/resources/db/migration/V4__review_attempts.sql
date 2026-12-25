-- How many times a review was started, so one that keeps getting interrupted is not retried forever.
ALTER TABLE review_jobs ADD COLUMN attempts INT NOT NULL DEFAULT 0;
-- Recovery looks for unfinished jobs every 30 seconds. Almost every row is finished.
CREATE INDEX idx_review_jobs_unfinished ON review_jobs(updated_at) WHERE status IN ('QUEUED','RUNNING');
