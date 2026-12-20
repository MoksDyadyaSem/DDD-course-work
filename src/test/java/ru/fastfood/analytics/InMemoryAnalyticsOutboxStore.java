package ru.fastfood.analytics;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import ru.fastfood.analytics.port.out.AnalyticsOutboxStore;

public final class InMemoryAnalyticsOutboxStore implements AnalyticsOutboxStore {

	private final Map<Long, MutableRow> byOrderId = new LinkedHashMap<>();
	private long nextId = 1;
	private long nextQueuePosition = 1;
	private ReconciliationState reconciliation = new ReconciliationState(false, 0, 0, 0);

	@Override
	public synchronized void insertNewIfAbsent(long orderId, OffsetDateTime completedAt, LocalDate restaurantDate,
			BigDecimal totalAmount, OffsetDateTime createdAt) {
		byOrderId.computeIfAbsent(orderId, id -> new MutableRow(nextId++, orderId, completedAt, restaurantDate,
				totalAmount, "NEW", 0, null, nextQueuePosition++));
	}

	@Override
	public synchronized void startReconciliation(long upperOrderId) {
		if (!reconciliation.active()) {
			reconciliation = new ReconciliationState(true, reconciliation.generation() + 1, 0, upperOrderId);
		}
	}

	@Override
	public synchronized ReconciliationState reconciliationState() {
		return reconciliation;
	}

	@Override
	public synchronized boolean enqueueReconciliation(ReconciliationState expected, long orderId,
			OffsetDateTime completedAt, LocalDate restaurantDate, BigDecimal totalAmount, OffsetDateTime createdAt) {
		if (!expected.equals(reconciliation) || !reconciliation.active()) {
			return false;
		}
		boolean missing = !byOrderId.containsKey(orderId);
		insertNewIfAbsent(orderId, completedAt, restaurantDate, totalAmount, createdAt);
		MutableRow row = byOrderId.get(orderId);
		if (missing || "SENT".equals(row.status) || "RECHECK".equals(row.status) || "VERIFY".equals(row.status)) {
			row.queuePosition = nextQueuePosition++;
		}
		if (missing || "SENT".equals(row.status)) {
			row.status = "RECHECK";
			row.publishedAt = null;
		}
		reconciliation = new ReconciliationState(true, expected.generation(), orderId, expected.upperOrderId());
		return true;
	}

	@Override
	public synchronized void finishReconciliation(ReconciliationState expected) {
		if (expected.equals(reconciliation) && reconciliation.active()) {
			reconciliation = new ReconciliationState(false, expected.generation(), expected.cursorOrderId(),
					expected.upperOrderId());
		}
	}

	@Override
	public synchronized List<OutboxRow> findPending(int limit) {
		return findByStatuses(limit, "NEW", "FAILED");
	}

	@Override
	public synchronized List<OutboxRow> findVerificationPending(int limit) {
		return findByStatuses(limit, "RECHECK", "VERIFY");
	}

	private List<OutboxRow> findByStatuses(int limit, String first, String second) {
		List<OutboxRow> pending = new ArrayList<>();
		for (MutableRow row : byOrderId.values()) {
			if (first.equals(row.status) || second.equals(row.status)) {
				pending.add(row.view());
			}
		}
		pending.sort(Comparator.comparingLong(row -> byOrderId.get(row.orderId()).queuePosition));
		return pending.subList(0, Math.min(limit, pending.size()));
	}

	@Override
	public synchronized void markSent(long id, long queuePosition, OffsetDateTime publishedAt) {
		MutableRow row = byId(id);
		if (row.queuePosition != queuePosition) {
			return;
		}
		row.status = "SENT";
		row.publishedAt = publishedAt;
		row.lastError = null;
		row.queuePosition = nextQueuePosition++;
	}

	@Override
	public synchronized void markFailed(long id, long queuePosition, String lastError) {
		MutableRow row = byId(id);
		if (row.queuePosition != queuePosition) {
			return;
		}
		if ("RECHECK".equals(row.status)) {
			row.status = "VERIFY";
		}
		else if (!"VERIFY".equals(row.status)) {
			row.status = "FAILED";
		}
		row.attempts++;
		row.lastError = lastError;
		row.queuePosition = nextQueuePosition++;
	}

	@Override
	public synchronized Optional<OutboxRow> findByOrderId(long orderId) {
		MutableRow row = byOrderId.get(orderId);
		return row == null ? Optional.empty() : Optional.of(row.view());
	}

	@Override
	public synchronized OutboxCounts counts() {
		int pending = 0;
		int failed = 0;
		int sent = 0;
		boolean checking = false;
		OffsetDateTime lastSuccess = null;
		for (MutableRow row : byOrderId.values()) {
			checking |= "RECHECK".equals(row.status) || "VERIFY".equals(row.status);
			switch (row.status) {
				case "NEW", "RECHECK" -> pending++;
				case "FAILED", "VERIFY" -> failed++;
				case "SENT" -> {
					if (reconciliation.active() && row.orderId > reconciliation.cursorOrderId()
							&& row.orderId <= reconciliation.upperOrderId()) {
						pending++;
					}
					else {
						sent++;
						if (row.publishedAt != null && (lastSuccess == null || row.publishedAt.isAfter(lastSuccess))) {
							lastSuccess = row.publishedAt;
						}
					}
				}
				default -> {
				}
			}
		}
		if (reconciliation.active() && pending == 0 && failed == 0) {
			pending = 1;
		}
		return new OutboxCounts(pending, failed, sent, lastSuccess, reconciliation.active() || checking);
	}

	public synchronized int size() {
		return byOrderId.size();
	}

	public synchronized String lastError(long orderId) {
		return byOrderId.get(orderId).lastError;
	}

	private MutableRow byId(long id) {
		return byOrderId.values().stream().filter(row -> row.id == id).findFirst().orElseThrow();
	}

	private static final class MutableRow {
		private final long id;
		private final long orderId;
		private final OffsetDateTime completedAt;
		private final LocalDate restaurantDate;
		private final BigDecimal totalAmount;
		private String status;
		private int attempts;
		private String lastError;
		private OffsetDateTime publishedAt;
		private long queuePosition;

		private MutableRow(long id, long orderId, OffsetDateTime completedAt, LocalDate restaurantDate,
				BigDecimal totalAmount, String status, int attempts, OffsetDateTime publishedAt, long queuePosition) {
			this.id = id;
			this.orderId = orderId;
			this.completedAt = completedAt;
			this.restaurantDate = restaurantDate;
			this.totalAmount = totalAmount;
			this.status = status;
			this.attempts = attempts;
			this.publishedAt = publishedAt;
			this.queuePosition = queuePosition;
		}

		private OutboxRow view() {
			return new OutboxRow(id, orderId, completedAt, restaurantDate, totalAmount, status, attempts, queuePosition);
		}
	}

}
