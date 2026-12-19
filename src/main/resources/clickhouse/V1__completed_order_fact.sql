CREATE TABLE IF NOT EXISTS completed_order_fact
(
    order_id Int64,
    completed_at DateTime64(3, 'Europe/Moscow'),
    restaurant_date Date,
    total_amount Decimal(12, 2),
    ingested_at DateTime64(3, 'Europe/Moscow')
)
ENGINE = ReplacingMergeTree(ingested_at)
ORDER BY order_id;
