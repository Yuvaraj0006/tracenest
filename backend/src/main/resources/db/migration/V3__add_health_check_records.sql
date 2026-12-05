-- Add persistent health-check probe history table (PostgreSQL)
CREATE TABLE IF NOT EXISTS health_check_records (
    id               UUID                     NOT NULL,
    service_id       UUID                     NOT NULL,
    status           VARCHAR(20)              NOT NULL,
    http_status_code INTEGER,
    response_time_ms BIGINT,
    error_message    VARCHAR(500),
    checked_at       TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_health_check_records PRIMARY KEY (id),
    CONSTRAINT fk_health_check_service FOREIGN KEY (service_id) REFERENCES services (id) ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS idx_health_check_service_checked_at ON health_check_records (service_id, checked_at DESC);
CREATE INDEX IF NOT EXISTS idx_health_check_status ON health_check_records (status);
