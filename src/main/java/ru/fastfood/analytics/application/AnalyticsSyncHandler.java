package ru.fastfood.analytics.application;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.concurrent.locks.ReentrantLock;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import ru.fastfood.analytics.port.in.AnalyticsSyncPort;
import ru.fastfood.analytics.port.in.SyncStatusView;
import ru.fastfood.analytics.port.out.AnalyticsOutboxStore.OutboxCounts;
import ru.fastfood.analytics.port.out.AnalyticsOutboxStore.OutboxRow;
import ru.fastfood.analytics.port.out.AnalyticsOutboxStore.ReconciliationState;
import ru.fastfood.analytics.port.out.AnalyticsOutboxStore;
import ru.fastfood.analytics.port.out.CompletedOrderFactStore.Fact;
import ru.fastfood.analytics.port.out.CompletedOrderFactStore;
import ru.fastfood.shared.port.CompletedOrderSource.CompletedOrderFact;
import ru.fastfood.shared.port.CompletedOrderSource;
import ru.fastfood.shared.port.RestaurantClock;

@Service
public class AnalyticsSyncHandler implements AnalyticsSyncPort {

	private static final Logger log = LoggerFactory.getLogger(AnalyticsSyncHandler.class);
	static final int BATCH_LIMIT = 50;

	private final AnalyticsOutboxStore outbox;
	private final CompletedOrderFactStore facts;
	private final CompletedOrderSource completedOrders;
	private final RestaurantClock clock;
	private final int targetLagSeconds;
	private final ReentrantLock deliveryLock = new ReentrantLock();
	private final ReentrantLock reconciliationLock = new ReentrantLock();

	public AnalyticsSyncHandler(AnalyticsOutboxStore outbox, CompletedOrderFactStore facts,
			CompletedOrderSource completedOrders, RestaurantClock clock,
			@Value("${fastfood.analytics.target-lag-seconds:5}") int targetLagSeconds) {
		this.outbox = outbox;
		this.facts = facts;
		this.completedOrders = completedOrders;
		this.clock = clock;
		this.targetLagSeconds = targetLagSeconds;
	}

	@Override
	public SyncStatusView status() {
		boolean available = facts.available();
		OutboxCounts counts = outbox.counts();
		OffsetDateTime lastSuccess = counts.lastSuccessAt() == null
				? null
				: counts.lastSuccessAt().atZoneSameInstant(clock.zone()).toOffsetDateTime();
		return new SyncStatusView(
				available,
				counts.pendingCount(),
				counts.failedCount(),
				counts.sentCount(),
				lastSuccess,
				targetLagSeconds,
				false,
				counts.reconciliationInProgress());
	}

	@Override
	public SyncStatusView retry() {
		if (!outbox.reconciliationState().active()) {
			outbox.startReconciliation(completedOrders.maxCompletedOrderId());
		}
		reconcileScheduled();
		deliverScheduled();
		return status();
	}

	/**
	 * New deliveries are independent of historical ClickHouse lookups.
	 */
	@Override
	public void deliverScheduled() {
		if (!deliveryLock.tryLock()) {
			return;
		}
		try {
			deliver(outbox.findPending(BATCH_LIMIT));
		}
		finally {
			deliveryLock.unlock();
		}
	}

	@Override
	public void reconcileScheduled() {
		if (!reconciliationLock.tryLock()) {
			return;
		}
		try {
			enqueueReconciliationBatch();
			deliver(outbox.findVerificationPending(BATCH_LIMIT));
		}
		finally {
			reconciliationLock.unlock();
		}
	}

	private void enqueueReconciliationBatch() {
		ReconciliationState state = outbox.reconciliationState();
		if (!state.active()) {
			return;
		}
		List<CompletedOrderFact> completed = completedOrders.findCompletedAfter(
				state.cursorOrderId(), state.upperOrderId(), BATCH_LIMIT);
		for (CompletedOrderFact fact : completed) {
			LocalDate restaurantDate = fact.completedAt().atZoneSameInstant(clock.zone()).toLocalDate();
			if (!outbox.enqueueReconciliation(state, fact.orderId(), fact.completedAt(), restaurantDate,
					fact.totalAmount(), clock.now())) {
				return;
			}
			state = new ReconciliationState(true, state.generation(), fact.orderId(), state.upperOrderId());
		}
		if (completed.size() < BATCH_LIMIT || state.cursorOrderId() >= state.upperOrderId()) {
			outbox.finishReconciliation(state);
		}
	}

	private void deliver(List<OutboxRow> pending) {
		if (!facts.available()) {
			return;
		}
		for (OutboxRow row : pending) {
			try {
				if (!facts.exists(row.orderId())) {
					facts.insert(new Fact(row.orderId(), row.completedAt(), row.restaurantDate(), row.totalAmount(),
							clock.now()));
				}
				outbox.markSent(row.id(), row.queuePosition(), clock.now());
			}
			catch (RuntimeException ex) {
				outbox.markFailed(row.id(), row.queuePosition(), safeError(ex));
				log.warn("Analytics outbox delivery failed for orderId={}", row.orderId());
			}
		}
	}

	static String safeError(Throwable ex) {
		String type = ex.getClass().getSimpleName();
		if (type.length() > 500) {
			return type.substring(0, 500);
		}
		return type;
	}

}
