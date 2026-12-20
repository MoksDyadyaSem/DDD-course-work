package ru.fastfood.analytics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.spy;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

import ru.fastfood.analytics.application.AnalyticsSyncHandler;
import ru.fastfood.analytics.port.out.CompletedOrderFactStore.Fact;
import ru.fastfood.orders.FixedRestaurantClock;
import ru.fastfood.shared.port.CompletedOrderSource;

class IndependentRecoveryProbeTest {
	private static final OffsetDateTime NOW = OffsetDateTime.parse("2026-12-19T13:10:02+03:00");
	private static final BigDecimal AMOUNT = new BigDecimal("350.00");

	@Test
	void interruptedReconciliationMustNotLeaveAFalseCompleteStatus() {
		var outbox = new InMemoryAnalyticsOutboxStore();
		var facts = new FakeCompletedOrderFactStore();
		var clock = new FixedRestaurantClock(NOW);
		CompletedOrderSource source = () -> List.of(fact(1), fact(2));
		var initial = new AnalyticsSyncHandler(outbox, facts, source, clock, 5);
		initial.retry();
		facts.remove(1);
		facts.remove(2);

		var interrupted = spy(facts);
		doThrow(new AssertionError("simulated process stop")).when(interrupted).exists(2);
		assertThrows(AssertionError.class,
				() -> new AnalyticsSyncHandler(outbox, interrupted, source, clock, 5).retry());

		var restarted = new AnalyticsSyncHandler(outbox, facts, source, clock, 5);
		assertTrue(restarted.status().reconciliationInProgress());
		assertEquals(1, restarted.status().sentCount());
		restarted.reconcileScheduled();
		assertEquals(0, restarted.status().pendingCount());
		assertEquals(0, restarted.status().failedCount());
		assertEquals(2, restarted.status().sentCount());
		assertEquals(2, facts.uniqueOrderCount(), "unfinished reconciliation must resume after restart");
	}

	@Test
	void twoWorkersMustNotOverwriteANewerFailedVerification() throws Exception {
		var outbox = new InMemoryAnalyticsOutboxStore();
		var facts = new FakeCompletedOrderFactStore();
		var clock = new FixedRestaurantClock(NOW);
		outbox.insertNewIfAbsent(1, NOW, NOW.toLocalDate(), AMOUNT, NOW);
		var row = outbox.findByOrderId(1).orElseThrow();
		outbox.markSent(row.id(), row.queuePosition(), NOW);
		outbox.startReconciliation(1);
		outbox.enqueueReconciliation(outbox.reconciliationState(), 1, NOW, NOW.toLocalDate(), AMOUNT, NOW);
		outbox.finishReconciliation(outbox.reconciliationState());
		row = outbox.findByOrderId(1).orElseThrow();
		outbox.markFailed(row.id(), row.queuePosition(), "prior failure");
		facts.insert(new Fact(1, NOW, NOW.toLocalDate(), AMOUNT, NOW));

		var checked = new CountDownLatch(1);
		var release = new CountDownLatch(1);
		var slowFacts = spy(facts);
		doAnswer(invocation -> {
			boolean present = (boolean) invocation.callRealMethod();
			checked.countDown();
			if (!release.await(5, TimeUnit.SECONDS)) {
				throw new IllegalStateException("test timed out");
			}
			return present;
		}).when(slowFacts).exists(1);
		var first = new AnalyticsSyncHandler(outbox, slowFacts, () -> List.of(fact(1)), clock, 5);
		var second = new AnalyticsSyncHandler(outbox, facts, () -> List.of(fact(1)), clock, 5);
		try (var executor = Executors.newSingleThreadExecutor()) {
			var delivery = executor.submit(first::reconcileScheduled);
			try {
				assertTrue(checked.await(5, TimeUnit.SECONDS));
				facts.remove(1);
				facts.setFailInsert(true);
				second.retry();
				assertEquals("VERIFY", outbox.findByOrderId(1).orElseThrow().status());
			}
			finally {
				release.countDown();
				delivery.get(5, TimeUnit.SECONDS);
			}
		}
		assertEquals("VERIFY", outbox.findByOrderId(1).orElseThrow().status(),
				"an older successful check must not overwrite a newer failure");
	}

	@Test
	void slowReconciliationMustNotBlockUnrelatedNewDelivery() throws Exception {
		var outbox = new InMemoryAnalyticsOutboxStore();
		var facts = spy(new FakeCompletedOrderFactStore());
		var clock = new FixedRestaurantClock(NOW);
		outbox.insertNewIfAbsent(1, NOW, NOW.toLocalDate(), AMOUNT, NOW);
		facts.insert(new Fact(1, NOW, NOW.toLocalDate(), AMOUNT, NOW));
		var row = outbox.findByOrderId(1).orElseThrow();
		outbox.markSent(row.id(), row.queuePosition(), NOW);
		var entered = new CountDownLatch(1);
		var release = new CountDownLatch(1);
		doAnswer(invocation -> {
			entered.countDown();
			if (!release.await(5, TimeUnit.SECONDS)) {
				throw new IllegalStateException("test timed out");
			}
			return invocation.callRealMethod();
		}).when(facts).exists(1);
		var handler = new AnalyticsSyncHandler(outbox, facts, () -> List.of(fact(1)), clock, 5);
		try (var executor = Executors.newSingleThreadExecutor()) {
			var retry = executor.submit(handler::retry);
			try {
				assertTrue(entered.await(5, TimeUnit.SECONDS));
				outbox.insertNewIfAbsent(2, NOW, NOW.toLocalDate(), AMOUNT, NOW);
				handler.deliverScheduled();
				assertEquals("SENT", outbox.findByOrderId(2).orElseThrow().status(),
						"a slow historic lookup must not stop new deliveries");
			}
			finally {
				release.countDown();
				retry.get(5, TimeUnit.SECONDS);
			}
		}
	}

	private static CompletedOrderSource.CompletedOrderFact fact(long id) {
		return new CompletedOrderSource.CompletedOrderFact(id, NOW, AMOUNT);
	}
}
