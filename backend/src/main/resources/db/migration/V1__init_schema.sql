-- TraceNest Initial PostgreSQL Schema (Flyway V1)
-- Matches JPA entities: ServiceEntity, TraceEntity, SpanEntity, AnomalyEntity,
-- IncidentEntity, AlertRuleEntity, AlertEntity, NotificationEntity.

-- 1. services (Registered Microservices + Health Monitoring State)
CREATE TABLE IF NOT EXISTS services (
    id                       UUID                     NOT NULL,
    service_name             VARCHAR(100)             NOT NULL,
    service_description      VARCHAR(500),
    service_status           VARCHAR(50)              NOT NULL,
    service_url              VARCHAR(500),
    health_check_url         VARCHAR(500),
    health_status            VARCHAR(20)              NOT NULL,
    last_health_check_at     TIMESTAMP(6) WITH TIME ZONE,
    health_response_time_ms  BIGINT,
    last_successful_check_at TIMESTAMP(6) WITH TIME ZONE,
    last_health_error        VARCHAR(500),
    created_at               TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_services PRIMARY KEY (id)
);

CREATE UNIQUE INDEX IF NOT EXISTS idx_services_name ON services (service_name);
CREATE INDEX IF NOT EXISTS idx_services_status ON services (service_status);
CREATE INDEX IF NOT EXISTS idx_services_health_status ON services (health_status);
CREATE INDEX IF NOT EXISTS idx_services_created_at ON services (created_at);

-- 2. traces (Distributed Execution Trace Summaries)
CREATE TABLE IF NOT EXISTS traces (
    id           UUID                     NOT NULL,
    trace_id     VARCHAR(64)              NOT NULL,
    service_name VARCHAR(100)             NOT NULL,
    endpoint     VARCHAR(255)             NOT NULL,
    http_method  VARCHAR(10)              NOT NULL,
    status_code  INTEGER                  NOT NULL,
    duration_ms  BIGINT                   NOT NULL,
    timestamp    TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    environment  VARCHAR(100),
    CONSTRAINT pk_traces PRIMARY KEY (id)
);

CREATE INDEX IF NOT EXISTS idx_traces_trace_id ON traces (trace_id);
CREATE INDEX IF NOT EXISTS idx_traces_service_name ON traces (service_name);
CREATE INDEX IF NOT EXISTS idx_traces_timestamp ON traces (timestamp);
CREATE INDEX IF NOT EXISTS idx_traces_status_code ON traces (status_code);

-- 3. spans (Individual Distributed Trace Spans)
CREATE TABLE IF NOT EXISTS spans (
    id              UUID                     NOT NULL,
    span_id         VARCHAR(64)              NOT NULL,
    parent_span_id  VARCHAR(64),
    trace_id        VARCHAR(64)              NOT NULL,
    service_name    VARCHAR(100)             NOT NULL,
    operation_name  VARCHAR(255)             NOT NULL,
    start_time      TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    end_time        TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    duration_ms     BIGINT                   NOT NULL,
    status          VARCHAR(20),
    environment     VARCHAR(100),
    error_message   VARCHAR(1000),
    attributes_json TEXT,
    trace_entity_id UUID,
    CONSTRAINT pk_spans PRIMARY KEY (id),
    CONSTRAINT fk_spans_trace_entity FOREIGN KEY (trace_entity_id) REFERENCES traces (id) ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS idx_spans_span_id ON spans (span_id);
CREATE INDEX IF NOT EXISTS idx_spans_trace_id ON spans (trace_id);
CREATE INDEX IF NOT EXISTS idx_spans_parent_span_id ON spans (parent_span_id);
CREATE INDEX IF NOT EXISTS idx_spans_service_name ON spans (service_name);
CREATE INDEX IF NOT EXISTS idx_spans_start_time ON spans (start_time);
CREATE INDEX IF NOT EXISTS idx_spans_duration_ms ON spans (duration_ms);
CREATE INDEX IF NOT EXISTS idx_spans_status ON spans (status);
CREATE INDEX IF NOT EXISTS idx_spans_trace_id_span_id ON spans (trace_id, span_id);
CREATE INDEX IF NOT EXISTS idx_spans_trace_entity_id ON spans (trace_entity_id);

-- 4. anomalies (Statistical Telemetry Anomalies)
CREATE TABLE IF NOT EXISTS anomalies (
    id                UUID                     NOT NULL,
    service_name      VARCHAR(100)             NOT NULL,
    operation_name    VARCHAR(255),
    anomaly_type      VARCHAR(40)              NOT NULL,
    severity          VARCHAR(20)              NOT NULL,
    observed_value    DOUBLE PRECISION         NOT NULL,
    expected_baseline DOUBLE PRECISION         NOT NULL,
    baseline_std_dev  DOUBLE PRECISION,
    deviation_score   DOUBLE PRECISION,
    metric_unit       VARCHAR(20)              NOT NULL,
    detected_at       TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    last_seen_at      TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    occurrence_count  INTEGER                  NOT NULL,
    deduplication_key VARCHAR(255)             NOT NULL,
    explanation       VARCHAR(1000)            NOT NULL,
    related_trace_ids VARCHAR(2000),
    incident_id       UUID,
    CONSTRAINT pk_anomalies PRIMARY KEY (id)
);

CREATE UNIQUE INDEX IF NOT EXISTS idx_anomalies_dedup_key ON anomalies (deduplication_key);
CREATE INDEX IF NOT EXISTS idx_anomalies_service_name ON anomalies (service_name);
CREATE INDEX IF NOT EXISTS idx_anomalies_type ON anomalies (anomaly_type);
CREATE INDEX IF NOT EXISTS idx_anomalies_severity ON anomalies (severity);
CREATE INDEX IF NOT EXISTS idx_anomalies_detected_at ON anomalies (detected_at);
CREATE INDEX IF NOT EXISTS idx_anomalies_incident_id ON anomalies (incident_id);

-- 5. incidents (Root Cause Analysis Incidents)
CREATE TABLE IF NOT EXISTS incidents (
    id                        UUID                     NOT NULL,
    incident_key              VARCHAR(255)             NOT NULL,
    status                    VARCHAR(25)              NOT NULL,
    primary_anomaly_id        UUID                     NOT NULL,
    related_anomaly_ids       VARCHAR(2000),
    affected_services         VARCHAR(1500),
    suspected_root_cause      VARCHAR(500)             NOT NULL,
    affected_operation        VARCHAR(255),
    severity                  VARCHAR(20)              NOT NULL,
    confidence_score          DOUBLE PRECISION         NOT NULL,
    conclusive                BOOLEAN                  NOT NULL,
    evidence                  VARCHAR(4000),
    contributing_factors      VARCHAR(4000),
    recommended_investigation VARCHAR(4000),
    examined_trace_ids        VARCHAR(2000),
    problem_summary           VARCHAR(1000)            NOT NULL,
    root_cause_rationale      VARCHAR(1500)            NOT NULL,
    created_at                TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    analysis_timestamp        TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_incidents PRIMARY KEY (id)
);

CREATE UNIQUE INDEX IF NOT EXISTS idx_incidents_key ON incidents (incident_key);
CREATE INDEX IF NOT EXISTS idx_incidents_primary_anomaly ON incidents (primary_anomaly_id);
CREATE INDEX IF NOT EXISTS idx_incidents_status ON incidents (status);
CREATE INDEX IF NOT EXISTS idx_incidents_severity ON incidents (severity);
CREATE INDEX IF NOT EXISTS idx_incidents_analysis_ts ON incidents (analysis_timestamp);
CREATE INDEX IF NOT EXISTS idx_incidents_created_at ON incidents (created_at);

-- 6. alert_rules (Configured Alerting Threshold Rules)
CREATE TABLE IF NOT EXISTS alert_rules (
    id                          UUID                     NOT NULL,
    rule_name                   VARCHAR(120)             NOT NULL,
    description                 VARCHAR(500),
    condition_type              VARCHAR(40)              NOT NULL,
    target_service_name         VARCHAR(100),
    threshold_value             DOUBLE PRECISION         NOT NULL,
    evaluation_interval_seconds INTEGER                  NOT NULL,
    cooldown_seconds            INTEGER                  NOT NULL,
    severity                    VARCHAR(20)              NOT NULL,
    enabled                     BOOLEAN                  NOT NULL,
    last_evaluated_at           TIMESTAMP(6) WITH TIME ZONE,
    created_at                  TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    updated_at                  TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_alert_rules PRIMARY KEY (id)
);

CREATE UNIQUE INDEX IF NOT EXISTS idx_alert_rules_name ON alert_rules (rule_name);
CREATE INDEX IF NOT EXISTS idx_alert_rules_enabled ON alert_rules (enabled);
CREATE INDEX IF NOT EXISTS idx_alert_rules_condition ON alert_rules (condition_type);
CREATE INDEX IF NOT EXISTS idx_alert_rules_created_at ON alert_rules (created_at);

-- 7. alerts (Alert Lifecycle Instances)
CREATE TABLE IF NOT EXISTS alerts (
    id                 UUID                     NOT NULL,
    rule_id            UUID,
    rule_name          VARCHAR(120)             NOT NULL,
    condition_type     VARCHAR(40)              NOT NULL,
    service_name       VARCHAR(100)             NOT NULL,
    title              VARCHAR(200)             NOT NULL,
    message            VARCHAR(1000)            NOT NULL,
    severity           VARCHAR(20)              NOT NULL,
    status             VARCHAR(20)              NOT NULL,
    deduplication_key  VARCHAR(255)             NOT NULL,
    observed_value     DOUBLE PRECISION,
    threshold_value    DOUBLE PRECISION,
    metric_unit        VARCHAR(30),
    related_anomaly_id UUID,
    occurrence_count   INTEGER                  NOT NULL,
    created_at         TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    updated_at         TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    last_triggered_at  TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    acknowledged_at    TIMESTAMP(6) WITH TIME ZONE,
    acknowledged_by    VARCHAR(100),
    resolved_at        TIMESTAMP(6) WITH TIME ZONE,
    resolution_note    VARCHAR(500),
    CONSTRAINT pk_alerts PRIMARY KEY (id)
);

CREATE INDEX IF NOT EXISTS idx_alerts_status ON alerts (status);
CREATE INDEX IF NOT EXISTS idx_alerts_severity ON alerts (severity);
CREATE INDEX IF NOT EXISTS idx_alerts_service ON alerts (service_name);
CREATE INDEX IF NOT EXISTS idx_alerts_dedup ON alerts (deduplication_key, status);
CREATE INDEX IF NOT EXISTS idx_alerts_created_at ON alerts (created_at);
CREATE INDEX IF NOT EXISTS idx_alerts_rule_id ON alerts (rule_id);

-- 8. notifications (In-App Alert Notifications)
CREATE TABLE IF NOT EXISTS notifications (
    id                      UUID                     NOT NULL,
    alert_id                UUID                     NOT NULL,
    service_name            VARCHAR(100)             NOT NULL,
    title                   VARCHAR(200)             NOT NULL,
    message                 VARCHAR(1000)            NOT NULL,
    severity                VARCHAR(20)              NOT NULL,
    event_type              VARCHAR(30)              NOT NULL,
    channel                 VARCHAR(30)              NOT NULL,
    webhook_delivery_status VARCHAR(30),
    is_read                 BOOLEAN                  NOT NULL,
    created_at              TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    read_at                 TIMESTAMP(6) WITH TIME ZONE,
    CONSTRAINT pk_notifications PRIMARY KEY (id)
);

CREATE INDEX IF NOT EXISTS idx_notifications_alert_id ON notifications (alert_id);
CREATE INDEX IF NOT EXISTS idx_notifications_is_read ON notifications (is_read);
CREATE INDEX IF NOT EXISTS idx_notifications_created_at ON notifications (created_at);
CREATE INDEX IF NOT EXISTS idx_notifications_service_name ON notifications (service_name);
