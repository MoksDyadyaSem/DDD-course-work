package ru.fastfood.analytics.adapter.out.jdbc;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import ru.fastfood.analytics.port.out.AnalyticsOutboxStore;

@Repository
public class JdbcAnalyticsOutboxStore implements AnalyticsOutboxStore {

	private final JdbcTemplate jdbc;

	public JdbcAnalyticsOutboxStore(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	/**
	 * Idempotent only when a row for {@code order_id} already exists.
	 * Any failed insert is propagated so the surrounding complete transaction rolls back.
	 * The customer_order row is locked to serialize complete and concurrent recovery.
	 */
	@Override
	@Transactional
	public void insertNewIfAbsent(long orderId, OffsetDateTime completedAt, LocalDate restaurantDate,
			BigDecimal totalAmount, OffsetDateTime createdAt) {
		lockOrder(orderId);
		if (findByOrderId(orderId).isPresent()) {
			return;
		}
		jdbc.update(
				"""
				INSERT INTO analytics_outbox (
				    order_id, event_type, completed_at, restaurant_date, total_amount,
				    status, attempts, last_error, created_at, published_at
				) VALUES (?, 'CustomerOrderCompleted', ?, ?, ?, 'NEW', 0, NULL, ?, NULL)
				""",
				orderId, completedAt, restaurantDate, totalAmount, createdAt);
		if (findByOrderId(orderId).isEmpty()) {
			throw new IllegalStateException("Analytics outbox insert did not persist order " + orderId);
		}
	}

	@Override
	public void startReconciliation(long upperOrderId) {
		jdbc.update(
				"""
				UPDATE analytics_reconciliation
				SET active = TRUE, generation = generation + 1, cursor_order_id = 0, upper_order_id = ?
				WHERE id = 1 AND active = FALSE
				""",
				upperOrderId);
	}

	@Override
	public ReconciliationState reconciliationState() {
		return jdbc.queryForObject(
				"SELECT active, generation, cursor_order_id, upper_order_id FROM analytics_reconciliation WHERE id = 1",
				(rs, rowNum) -> mapReconciliation(rs));
	}

	@Override
	@Transactional
	public boolean enqueueReconciliation(ReconciliationState expected, long orderId, OffsetDateTime completedAt,
			LocalDate restaurantDate, BigDecimal totalAmount, OffsetDateTime createdAt) {
		ReconciliationState current = jdbc.queryForObject(
				"SELECT active, generation, cursor_order_id, upper_order_id FROM analytics_reconciliation WHERE id = 1 FOR UPDATE",
				(rs, rowNum) -> mapReconciliation(rs));
		if (!expected.equals(current) || !current.active()) {
			return false;
		}
		lockOrder(orderId);
		boolean missing = findByOrderId(orderId).isEmpty();
		insertNewIfAbsent(orderId, completedAt, restaurantDate, totalAmount, createdAt);
		jdbc.update(
				"""
				UPDATE analytics_outbox
				SET queue_position = CASE WHEN status IN ('SENT', 'RECHECK', 'VERIFY') OR ? = TRUE
				                          THEN nextval('analytics_outbox_queue_seq') ELSE queue_position END,
				    published_at = CASE WHEN status = 'SENT' THEN NULL ELSE published_at END,
				    status = CASE WHEN status = 'SENT' OR ? = TRUE THEN 'RECHECK' ELSE status END
				WHERE order_id = ?
				""",
				missing, missing, orderId);
		jdbc.update("UPDATE analytics_reconciliation SET cursor_order_id = ? WHERE id = 1", orderId);
		return true;
	}

	@Override
	public void finishReconciliation(ReconciliationState expected) {
		jdbc.update(
				"""
				UPDATE analytics_reconciliation SET active = FALSE
				WHERE id = 1 AND active = TRUE AND generation = ? AND cursor_order_id = ? AND upper_order_id = ?
				""",
				expected.generation(), expected.cursorOrderId(), expected.upperOrderId());
	}

	@Override
	public List<OutboxRow> findPending(int limit) {
		return jdbc.query(
				"""
				SELECT id, order_id, completed_at, restaurant_date, total_amount, status, attempts, queue_position
				FROM analytics_outbox
				WHERE status IN ('NEW', 'FAILED')
				ORDER BY queue_position ASC, id ASC
				LIMIT ?
				""",
				this::mapRow,
				limit);
	}

	@Override
	public List<OutboxRow> findVerificationPending(int limit) {
		return jdbc.query(
				"""
				SELECT id, order_id, completed_at, restaurant_date, total_amount, status, attempts, queue_position
				FROM analytics_outbox
				WHERE status IN ('RECHECK', 'VERIFY')
				ORDER BY queue_position ASC, id ASC
				LIMIT ?
				""",
				this::mapRow,
				limit);
	}

	@Override
	public void markSent(long id, long queuePosition, OffsetDateTime publishedAt) {
		jdbc.update(
				"""
				UPDATE analytics_outbox
				SET status = 'SENT', published_at = ?, last_error = NULL,
				    queue_position = nextval('analytics_outbox_queue_seq')
				WHERE id = ? AND queue_position = ?
				""",
				publishedAt, id, queuePosition);
	}

	@Override
	public void markFailed(long id, long queuePosition, String lastError) {
		jdbc.update(
				"""
				UPDATE analytics_outbox
				SET status = CASE WHEN status IN ('RECHECK', 'VERIFY') THEN 'VERIFY' ELSE 'FAILED' END,
				    attempts = attempts + 1, last_error = ?,
				    queue_position = nextval('analytics_outbox_queue_seq')
				WHERE id = ? AND queue_position = ?
				""",
				lastError, id, queuePosition);
	}

	@Override
	public Optional<OutboxRow> findByOrderId(long orderId) {
		List<OutboxRow> rows = jdbc.query(
				"""
				SELECT id, order_id, completed_at, restaurant_date, total_amount, status, attempts, queue_position
				FROM analytics_outbox
				WHERE order_id = ?
				""",
				this::mapRow,
				orderId);
		return rows.stream().findFirst();
	}

	@Override
	public OutboxCounts counts() {
		return jdbc.queryForObject(
				"""
				SELECT r.active,
				       COUNT(CASE WHEN o.status IN ('NEW', 'RECHECK')
				                       OR (o.status = 'SENT' AND r.active = TRUE
				                           AND o.order_id > r.cursor_order_id AND o.order_id <= r.upper_order_id)
				                  THEN 1 END) AS pending,
				       COUNT(CASE WHEN o.status IN ('FAILED', 'VERIFY') THEN 1 END) AS failed,
				       COUNT(CASE WHEN o.status IN ('RECHECK', 'VERIFY') THEN 1 END) AS checking,
				       COUNT(CASE WHEN o.status = 'SENT' AND (r.active = FALSE
				                       OR o.order_id <= r.cursor_order_id OR o.order_id > r.upper_order_id)
				                  THEN 1 END) AS sent,
				       MAX(CASE WHEN o.status = 'SENT' AND (r.active = FALSE
				                       OR o.order_id <= r.cursor_order_id OR o.order_id > r.upper_order_id)
				                THEN o.published_at END) AS last_success
				FROM analytics_reconciliation r LEFT JOIN analytics_outbox o ON 1 = 1
				WHERE r.id = 1
				GROUP BY r.active
				""",
				(rs, rowNum) -> {
					int pending = rs.getInt("pending");
					int failed = rs.getInt("failed");
					boolean active = rs.getBoolean("active");
					return new OutboxCounts(active && pending == 0 && failed == 0 ? 1 : pending, failed,
							rs.getInt("sent"), JdbcTime.read(rs, "last_success"),
							active || rs.getInt("checking") > 0);
				});
	}

	private ReconciliationState mapReconciliation(ResultSet rs) throws SQLException {
		return new ReconciliationState(rs.getBoolean("active"), rs.getLong("generation"),
				rs.getLong("cursor_order_id"), rs.getLong("upper_order_id"));
	}

	private void lockOrder(long orderId) {
		jdbc.query(
				"SELECT id FROM customer_order WHERE id = ? FOR UPDATE",
				(rs, rowNum) -> rs.getLong("id"),
				orderId);
	}

	private OutboxRow mapRow(ResultSet rs, int rowNum) throws SQLException {
		return new OutboxRow(
				rs.getLong("id"),
				rs.getLong("order_id"),
				JdbcTime.read(rs, "completed_at"),
				rs.getObject("restaurant_date", LocalDate.class),
				rs.getBigDecimal("total_amount"),
				rs.getString("status"),
				rs.getInt("attempts"),
				rs.getLong("queue_position"));
	}

}
