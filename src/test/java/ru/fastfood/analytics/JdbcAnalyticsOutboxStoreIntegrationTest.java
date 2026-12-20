package ru.fastfood.analytics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import ru.fastfood.analytics.adapter.out.jdbc.JdbcAnalyticsOutboxStore;
import ru.fastfood.analytics.port.out.AnalyticsOutboxStore;

@SpringBootTest(properties = {
		"fastfood.clickhouse.enabled=false",
		"fastfood.analytics.poll-interval-ms=3600000",
		"spring.datasource.url=jdbc:h2:mem:analytics_outbox_it;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
class JdbcAnalyticsOutboxStoreIntegrationTest {

	private static final OffsetDateTime COMPLETED_AT = OffsetDateTime.parse("2026-12-20T00:30:00+03:00");

	@Autowired
	private AnalyticsOutboxStore outbox;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private PlatformTransactionManager transactionManager;

	@Autowired
	private ThreadPoolTaskScheduler taskScheduler;

	private Long orderId;
	private final List<Long> createdOrders = new ArrayList<>();

	@Test
	void schedulingKeepsAThreadAvailableForNewDeliveries() {
		assertTrue(taskScheduler.getScheduledThreadPoolExecutor().getCorePoolSize() >= 2);
	}

	@AfterEach
	void tearDown() {
		for (long id : createdOrders) {
			jdbc.update("DELETE FROM analytics_outbox WHERE order_id = ?", id);
			jdbc.update("DELETE FROM customer_order WHERE id = ?", id);
		}
		createdOrders.clear();
		orderId = null;
	}

	@Test
	void duplicateOrderIdIsIdempotentAndKeepsSingleRow() {
		orderId = insertCompletedOrder();
		outbox.insertNewIfAbsent(orderId, COMPLETED_AT, LocalDate.parse("2026-12-20"), new BigDecimal("350.00"),
				COMPLETED_AT);
		outbox.insertNewIfAbsent(orderId, COMPLETED_AT, LocalDate.parse("2026-12-20"), new BigDecimal("350.00"),
				COMPLETED_AT);

		Integer count = jdbc.queryForObject(
				"SELECT COUNT(*) FROM analytics_outbox WHERE order_id = ?", Integer.class, orderId);
		assertEquals(1, count);
		assertEquals(LocalDate.parse("2026-12-20"), outbox.findByOrderId(orderId).orElseThrow().restaurantDate());
	}

	@Test
	void foreignKeyFailureIsNotTreatedAsSuccessfulDuplicate() {
		assertThrows(DataIntegrityViolationException.class, () -> outbox.insertNewIfAbsent(
				9_000_001L,
				COMPLETED_AT,
				LocalDate.parse("2026-12-20"),
				new BigDecimal("350.00"),
				COMPLETED_AT));
		assertTrue(outbox.findByOrderId(9_000_001L).isEmpty());
	}

	@Test
	void checkConstraintFailureRollsBackTheSurroundingTransaction() {
		orderId = insertReadyOrder();
		TransactionTemplate tx = new TransactionTemplate(transactionManager);
		assertThrows(DataIntegrityViolationException.class, () -> tx.executeWithoutResult(status -> {
			jdbc.update("UPDATE customer_order SET status = 'COMPLETED', completed_at = ? WHERE id = ?",
					COMPLETED_AT, orderId);
			jdbc.update(
					"""
					INSERT INTO analytics_outbox (
					    order_id, event_type, completed_at, restaurant_date, total_amount,
					    status, attempts, created_at
					) VALUES (?, 'NotARealEvent', ?, ?, ?, 'NEW', 0, ?)
					""",
					orderId, COMPLETED_AT, LocalDate.parse("2026-12-20"), new BigDecimal("350.00"), COMPLETED_AT);
		}));

		assertEquals("READY", jdbc.queryForObject("SELECT status FROM customer_order WHERE id = ?", String.class, orderId));
		Integer count = jdbc.queryForObject(
				"SELECT COUNT(*) FROM analytics_outbox WHERE order_id = ?", Integer.class, orderId);
		assertEquals(0, count);
	}

	@Test
	void failedRowsRotatePersistentlyBehindNewRowsAndRemainRetryable() {
		List<Long> ids = new ArrayList<>();
		for (int i = 0; i < 51; i++) {
			long id = insertCompletedOrder();
			ids.add(id);
			outbox.insertNewIfAbsent(id, COMPLETED_AT, COMPLETED_AT.toLocalDate(), BigDecimal.ONE, COMPLETED_AT);
		}
		for (int i = 0; i < 50; i++) {
			var row = outbox.findByOrderId(ids.get(i)).orElseThrow();
			outbox.markFailed(row.id(), row.queuePosition(), "TestFailure");
		}

		AnalyticsOutboxStore reopened = new JdbcAnalyticsOutboxStore(jdbc);
		List<AnalyticsOutboxStore.OutboxRow> next = reopened.findPending(50);
		assertEquals(ids.get(50).longValue(), next.get(0).orderId());
		assertEquals(ids.get(0).longValue(), next.get(1).orderId());
		assertEquals(1, next.get(1).attempts());
	}

	@Test
	void reconciliationCursorAndRecheckStateCommitOrRollBackTogether() {
		orderId = insertCompletedOrder();
		outbox.insertNewIfAbsent(orderId, COMPLETED_AT, COMPLETED_AT.toLocalDate(), BigDecimal.ONE, COMPLETED_AT);
		var row = outbox.findByOrderId(orderId).orElseThrow();
		outbox.markSent(row.id(), row.queuePosition(), COMPLETED_AT);
		outbox.startReconciliation(orderId);
		var state = outbox.reconciliationState();
		assertEquals(0, outbox.counts().sentCount());
		assertEquals(1, outbox.counts().pendingCount());
		TransactionTemplate tx = new TransactionTemplate(transactionManager);

		assertThrows(IllegalStateException.class, () -> tx.executeWithoutResult(status -> {
			assertTrue(outbox.enqueueReconciliation(state, orderId, COMPLETED_AT, COMPLETED_AT.toLocalDate(),
					BigDecimal.ONE, COMPLETED_AT));
			throw new IllegalStateException("rollback");
		}));
		assertEquals(state, outbox.reconciliationState());
		assertEquals("SENT", outbox.findByOrderId(orderId).orElseThrow().status());
		assertTrue(outbox.enqueueReconciliation(state, orderId, COMPLETED_AT, COMPLETED_AT.toLocalDate(),
				BigDecimal.ONE, COMPLETED_AT));
		assertEquals(orderId.longValue(), outbox.reconciliationState().cursorOrderId());
		assertEquals("RECHECK", outbox.findByOrderId(orderId).orElseThrow().status());
		outbox.finishReconciliation(state);
		assertTrue(outbox.reconciliationState().active());
		outbox.finishReconciliation(outbox.reconciliationState());
		var check = outbox.findVerificationPending(1).get(0);
		outbox.markFailed(check.id(), check.queuePosition(), "LookupFailure");
		AnalyticsOutboxStore reopened = new JdbcAnalyticsOutboxStore(jdbc);
		assertEquals("VERIFY", reopened.findVerificationPending(1).get(0).status());
		assertEquals(1, reopened.counts().failedCount());
		assertEquals(0, reopened.counts().sentCount());
	}

	@Test
	void staleDeliveryCannotOverwriteANewerVerificationOrSuccess() {
		orderId = insertCompletedOrder();
		outbox.insertNewIfAbsent(orderId, COMPLETED_AT, COMPLETED_AT.toLocalDate(), BigDecimal.ONE, COMPLETED_AT);
		var row = outbox.findByOrderId(orderId).orElseThrow();
		outbox.markSent(row.id(), row.queuePosition(), COMPLETED_AT);
		outbox.startReconciliation(orderId);
		outbox.enqueueReconciliation(outbox.reconciliationState(), orderId, COMPLETED_AT, COMPLETED_AT.toLocalDate(),
				BigDecimal.ONE, COMPLETED_AT);
		outbox.finishReconciliation(outbox.reconciliationState());
		row = outbox.findByOrderId(orderId).orElseThrow();
		outbox.markFailed(row.id(), row.queuePosition(), "LookupFailure");
		var stale = outbox.findByOrderId(orderId).orElseThrow();
		outbox.startReconciliation(orderId);
		outbox.enqueueReconciliation(outbox.reconciliationState(), orderId, COMPLETED_AT, COMPLETED_AT.toLocalDate(),
				BigDecimal.ONE, COMPLETED_AT);
		outbox.finishReconciliation(outbox.reconciliationState());
		outbox.markSent(stale.id(), stale.queuePosition(), COMPLETED_AT);
		assertEquals("VERIFY", outbox.findByOrderId(orderId).orElseThrow().status());

		var current = outbox.findByOrderId(orderId).orElseThrow();
		outbox.markSent(current.id(), current.queuePosition(), COMPLETED_AT);
		outbox.markFailed(current.id(), current.queuePosition(), "LateFailure");
		assertEquals("SENT", outbox.findByOrderId(orderId).orElseThrow().status());
	}

	private long insertCompletedOrder() {
		return insertOrder("COMPLETED");
	}

	private long insertReadyOrder() {
		return insertOrder("READY");
	}

	private long insertOrder(String status) {
		KeyHolder keys = new GeneratedKeyHolder();
		jdbc.update(connection -> {
			PreparedStatement ps = connection.prepareStatement(
					"""
					INSERT INTO customer_order (status, total_amount, created_at, completed_at)
					VALUES (?, 350.00, ?, ?)
					""",
					Statement.RETURN_GENERATED_KEYS);
			ps.setString(1, status);
			ps.setObject(2, COMPLETED_AT);
			ps.setObject(3, "COMPLETED".equals(status) ? COMPLETED_AT : null);
			return ps;
		}, keys);
		long id = keys.getKey().longValue();
		createdOrders.add(id);
		return id;
	}

}
