-- Add explicit demo marker to services and alerts (H2 PostgreSQL compatibility mode)
ALTER TABLE services ADD COLUMN IF NOT EXISTS is_demo BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE alerts ADD COLUMN IF NOT EXISTS is_demo BOOLEAN NOT NULL DEFAULT FALSE;

CREATE INDEX IF NOT EXISTS idx_services_is_demo ON services (is_demo);
CREATE INDEX IF NOT EXISTS idx_alerts_is_demo ON alerts (is_demo);
