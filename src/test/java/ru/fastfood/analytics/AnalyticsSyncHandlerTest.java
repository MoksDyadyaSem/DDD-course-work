package ru.fastfood.analytics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import ru.fastfood.analytics.adapter.out.jdbc.OutboxCompletedOrderSink;
import ru.fastfood.analytics.application.AnalyticsSyncHandler;
import ru.fastfood.analytics.port.in.SyncStatusView;
import ru.fastfood.orders.FixedRestaurantClock;
import ru.fastfood.shared.port.CompletedOrderSource;

class AnalyticsSyncHandlerTest {

	private static final OffsetDateTime NOW = OffsetDateTime.parse("2026-12-19T13:10:02+03:00");

	private InMemoryAnalyticsOutboxStore outbox;
	private FakeCompletedOrderFactStore facts;
	private List<CompletedOrderSource.CompletedOrderFact> completed;
	private CountingCompletedOrderSource completedSource;
	private AnalyticsSyncHandler sync;
	private OutboxCompletedOrderSink sink;

	@BeforeEach
	void setUp() {
		outbox = new InMemoryAnalyticsOutboxStore();
		facts = new FakeCompletedOrderFactStore();
		completed = new ArrayList<>();
		completedSource = new CountingCompletedOrderSource(completed);
		FixedRestaurantClock clock = new FixedRestaurantClock(NOW);
		sink = new OutboxCompletedOrderSink(outbox, clock);
		sync = new AnalyticsSyncHandler(outbox, facts, completedSource, clock, 5);
	}

	@Test
	void completeWritesOneOutboxRowAndRetryDoesNotDoubleCount() {
		sink.publish(7, NOW, new BigDecimal("740.00"));
		sink.publish(7, NOW, new BigDecimal("740.00"));
		assertEquals(1, outbox.size());

		completed.add(new CompletedOrderSource.CompletedOrderFact(7, NOW, new BigDecimal("740.00")));
		SyncStatusView first = sync.retry();
		assertEquals(1, first.sentCount());
		assertEquals(1, facts.uniqueOrderCount());
		assertEquals(5, first.targetLagSeconds());
		assertFalse(first.lagGuarantee());

		SyncStatusView second = sync.retry();
		assertEquals(1, second.sentCount());
		assertEquals(1, facts.uniqueOrderCount());
		assertEquals(new BigDecimal("740.00"),
				facts.query(NOW.toLocalDate(), NOW.toLocalDate()).completedOrdersAmount());
	}

	@Test
	void clickHouseOutageKeepsOutboxPendingAndStatusReadable() {
		sink.publish(8, NOW, new BigDecimal("350.00"));
		facts.setAvailable(false);

		SyncStatusView status = sync.retry();
		assertFalse(status.clickhouseAvailable());
		assertEquals(1, status.pendingCount());
		assertEquals(0, status.sentCount());
		assertEquals(0, facts.uniqueOrderCount());
	}

	@Test
	void failedInsertIsMarkedFailedWithoutLeakingSql() {
		sink.publish(9, NOW, new BigDecimal("390.00"));
		facts.setFailInsert(true);

		sync.retry();
		assertEquals("FAILED", outbox.findByOrderId(9).orElseThrow().status());
		assertEquals("IllegalStateException", outbox.lastError(9));
		assertFalse(outbox.lastError(9).toLowerCase().contains("insert"));
		assertFalse(outbox.lastError(9).toLowerCase().contains("jdbc"));
	}

	@Test
	void recoveryRedeliversCompletedOrderMissingFromClickHouse() {
		completed.add(new CompletedOrderSource.CompletedOrderFact(10, NOW, new BigDecimal("150.00")));
		facts.setAvailable(true);

		SyncStatusView status = sync.retry();
		assertTrue(status.clickhouseAvailable());
		assertEquals(1, status.sentCount());
		assertEquals(1, facts.uniqueOrderCount());
	}

	@Test
	void scheduledDeliveryDoesNotScanAllCompletedOrders() {
		for (int i = 0; i < 8; i++) {
			long orderId = 100 + i;
			completed.add(new CompletedOrderSource.CompletedOrderFact(orderId, NOW, new BigDecimal("350.00")));
			sink.publish(orderId, NOW, new BigDecimal("350.00"));
		}
		sync.retry();
		assertEquals(8, facts.uniqueOrderCount());
		completedSource.reset();
		int existsBefore = facts.existsCalls();

		sync.deliverScheduled();
		sync.deliverScheduled();

		assertEquals(0, completedSource.calls());
		assertEquals(existsBefore, facts.existsCalls());
		assertEquals(8, facts.uniqueOrderCount());
	}

	@Test
	void reconciliationContinuesInBoundedBatchesAndReportsUnfinishedWork() {
		for (long id = 1; id <= 121; id++) {
			completed.add(new CompletedOrderSource.CompletedOrderFact(id, NOW, new BigDecimal("1.00")));
		}

		SyncStatusView first = sync.retry();
		assertTrue(first.reconciliationInProgress());
		assertTrue(first.pendingCount() > 0);
		assertEquals(50, first.sentCount());

		sync.reconcileScheduled();
		sync.deliverScheduled();
		assertEquals(100, sync.status().sentCount());
		assertTrue(sync.status().reconciliationInProgress());

		sync.reconcileScheduled();
		sync.deliverScheduled();
		assertFalse(sync.status().reconciliationInProgress());
		assertEquals(121, sync.status().sentCount());
		assertEquals(121, facts.uniqueOrderCount());
	}

	@Test
	void scheduledDeliveryCatchesRemainingNewRowsAfterClickHouseReturns() {
		sink.publish(12, NOW, new BigDecimal("350.00"));
		facts.setAvailable(false);
		sync.deliverScheduled();
		assertEquals("NEW", outbox.findByOrderId(12).orElseThrow().status());
		assertEquals(0, facts.uniqueOrderCount());

		facts.setAvailable(true);
		completedSource.reset();
		sync.deliverScheduled();

		assertEquals(0, completedSource.calls());
		assertEquals("SENT", outbox.findByOrderId(12).orElseThrow().status());
		assertEquals(1, facts.uniqueOrderCount());
	}

	@Test
	void scheduledDeliveryCatchesRemainingFailedRowsAfterClickHouseReturns() {
		sink.publish(14, NOW, new BigDecimal("350.00"));
		facts.setFailInsert(true);
		sync.deliverScheduled();
		assertEquals("FAILED", outbox.findByOrderId(14).orElseThrow().status());

		facts.setFailInsert(false);
		facts.setAvailable(true);
		completedSource.reset();
		sync.deliverScheduled();

		assertEquals(0, completedSource.calls());
		assertEquals("SENT", outbox.findByOrderId(14).orElseThrow().status());
		assertEquals(1, facts.uniqueOrderCount());
	}

	@Test
	void scheduledDeliveryDoesNotRestoreLostSentFact() {
		completed.add(new CompletedOrderSource.CompletedOrderFact(15, NOW, new BigDecimal("740.00")));
		sync.retry();
		facts.remove(15);
		completedSource.reset();

		sync.deliverScheduled();

		assertEquals(0, completedSource.calls());
		assertEquals(0, facts.uniqueOrderCount());
		assertEquals("SENT", outbox.findByOrderId(15).orElseThrow().status());
	}

	@Test
	void retryRestoresFactLostFromClickHouse() {
		completed.add(new CompletedOrderSource.CompletedOrderFact(13, NOW, new BigDecimal("740.00")));
		sync.retry();
		assertEquals("SENT", outbox.findByOrderId(13).orElseThrow().status());
		assertTrue(facts.exists(13));

		facts.remove(13);
		assertEquals(0, facts.uniqueOrderCount());

		SyncStatusView restored = sync.retry();
		assertEquals(1, restored.sentCount());
		assertTrue(facts.exists(13));
		assertEquals(new BigDecimal("740.00"),
				facts.query(NOW.toLocalDate(), NOW.toLocalDate()).completedOrdersAmount());
	}

	@Test
	void failedReconciliationIsVisibleAndAutomaticallyRechecksBeforeRestoring() {
		completed.add(new CompletedOrderSource.CompletedOrderFact(20, NOW, new BigDecimal("740.00")));
		completed.add(new CompletedOrderSource.CompletedOrderFact(21, NOW, new BigDecimal("350.00")));
		sync.retry();
		facts.remove(20);
		int insertsBefore = facts.insertCalls();
		facts.setFailLookup(true);

		SyncStatusView failed = sync.retry();
		assertTrue(failed.clickhouseAvailable());
		assertEquals(2, failed.failedCount());
		assertEquals(0, failed.sentCount());
		assertEquals(insertsBefore, facts.insertCalls());
		sync.reconcileScheduled();
		assertEquals(2, sync.status().failedCount());
		assertEquals(insertsBefore, facts.insertCalls());

		facts.setFailLookup(false);
		sync.reconcileScheduled();
		assertEquals(2, sync.status().sentCount());
		assertEquals(0, sync.status().failedCount());
		assertEquals(insertsBefore + 1, facts.insertCalls());
		assertEquals(2, facts.uniqueOrderCount());
		assertEquals(new BigDecimal("1090.00"),
				facts.query(NOW.toLocalDate(), NOW.toLocalDate()).completedOrdersAmount());
	}

	@Test
	void reconciliationDuringOutageIsRetriedWithoutAnotherManualRequest() {
		completed.add(new CompletedOrderSource.CompletedOrderFact(30, NOW, new BigDecimal("740.00")));
		completed.add(new CompletedOrderSource.CompletedOrderFact(31, NOW, new BigDecimal("350.00")));
		sync.retry();
		facts.remove(30);
		int insertsBefore = facts.insertCalls();
		facts.setAvailable(false);

		SyncStatusView failed = sync.retry();
		assertFalse(failed.clickhouseAvailable());
		assertEquals(2, failed.pendingCount());
		assertEquals(0, failed.sentCount());

		facts.setAvailable(true);
		sync.reconcileScheduled();
		assertEquals(2, sync.status().sentCount());
		assertEquals(0, sync.status().failedCount());
		assertEquals(insertsBefore + 1, facts.insertCalls());
		assertEquals(2, facts.uniqueOrderCount());
	}

	@Test
	void permanentlyFailingBatchDoesNotBlockLaterOrders() {
		for (long id = 100; id < 150; id++) {
			sink.publish(id, NOW, new BigDecimal("1.00"));
			facts.failInsertFor(id);
		}
		sink.publish(150, NOW, new BigDecimal("350.00"));

		sync.deliverScheduled();
		for (long id = 151; id < 251; id++) {
			sink.publish(id, NOW, new BigDecimal("1.00"));
		}
		sync.deliverScheduled();

		assertEquals("SENT", outbox.findByOrderId(150).orElseThrow().status());
		assertEquals(50, sync.status().failedCount());
		assertEquals(2, outbox.findByOrderId(100).orElseThrow().attempts());
		sync.deliverScheduled();
		sync.deliverScheduled();
		sync.deliverScheduled();
		assertEquals("SENT", outbox.findByOrderId(250).orElseThrow().status());
	}

	@Test
	void duplicateInsertAfterLostMarkSentDoesNotIncreaseReport() {
		sink.publish(11, NOW, new BigDecimal("350.00"));
		facts.insert(new ru.fastfood.analytics.port.out.CompletedOrderFactStore.Fact(
				11, NOW, NOW.toLocalDate(), new BigDecimal("350.00"), NOW));
		assertEquals("NEW", outbox.findByOrderId(11).orElseThrow().status());
		int insertsBefore = facts.insertCalls();

		sync.retry();
		assertEquals(1, facts.uniqueOrderCount());
		assertEquals(insertsBefore, facts.insertCalls());
		assertEquals("SENT", outbox.findByOrderId(11).orElseThrow().status());
	}

	private static final class CountingCompletedOrderSource implements CompletedOrderSource {

		private final List<CompletedOrderFact> completed;
		private int calls;

		private CountingCompletedOrderSource(List<CompletedOrderFact> completed) {
			this.completed = completed;
		}

		@Override
		public List<CompletedOrderFact> findCompleted() {
			calls++;
			return List.copyOf(completed);
		}

		private int calls() {
			return calls;
		}

		private void reset() {
			calls = 0;
		}

	}

}
