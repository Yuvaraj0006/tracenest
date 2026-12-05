-- Add explicit demo telemetry marker to traces and spans (H2 local/test)
ALTER TABLE traces ADD COLUMN IF NOT EXISTS is_demo BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE spans ADD COLUMN IF NOT EXISTS is_demo BOOLEAN NOT NULL DEFAULT FALSE;

CREATE INDEX IF NOT EXISTS idx_traces_is_demo ON traces (is_demo);
CREATE INDEX IF NOT EXISTS idx_spans_is_demo ON spans (is_demo);
