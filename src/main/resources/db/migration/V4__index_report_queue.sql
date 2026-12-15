ALTER TABLE reports ADD COLUMN started_at TIMESTAMPTZ;

CREATE INDEX idx_reports_pending ON reports (id) WHERE status = 'PENDING';
CREATE INDEX idx_reports_processing ON reports (started_at, id) WHERE status = 'PROCESSING';
