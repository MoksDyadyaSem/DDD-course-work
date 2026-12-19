CREATE TABLE analytics_reconciliation (
    id INTEGER PRIMARY KEY,
    active BOOLEAN NOT NULL,
    generation BIGINT NOT NULL,
    cursor_order_id BIGINT NOT NULL,
    upper_order_id BIGINT NOT NULL,
    CONSTRAINT ck_analytics_reconciliation_singleton CHECK (id = 1)
);

INSERT INTO analytics_reconciliation (id, active, generation, cursor_order_id, upper_order_id)
VALUES (1, FALSE, 0, 0, 0);

ALTER TABLE analytics_outbox DROP CONSTRAINT ck_analytics_outbox_status;
ALTER TABLE analytics_outbox ADD CONSTRAINT ck_analytics_outbox_status
    CHECK (status IN ('NEW', 'FAILED', 'RECHECK', 'VERIFY', 'SENT'));
