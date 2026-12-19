CREATE SEQUENCE analytics_outbox_queue_seq;

ALTER TABLE analytics_outbox
    ADD COLUMN queue_position BIGINT DEFAULT nextval('analytics_outbox_queue_seq') NOT NULL;

ALTER TABLE analytics_outbox DROP CONSTRAINT ck_analytics_outbox_status;
ALTER TABLE analytics_outbox ADD CONSTRAINT ck_analytics_outbox_status
    CHECK (status IN ('NEW', 'FAILED', 'VERIFY', 'SENT'));

CREATE INDEX ix_analytics_outbox_queue ON analytics_outbox (status, queue_position);
