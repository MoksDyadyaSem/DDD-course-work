package ru.fastfood.analytics.port.out;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

public interface AnalyticsOutboxStore {

	void insertNewIfAbsent(long orderId, OffsetDateTime completedAt, LocalDate restaurantDate, BigDecimal totalAmount,
			OffsetDateTime createdAt);

	void startReconciliation(long upperOrderId);

	ReconciliationState reconciliationState();

	boolean enqueueReconciliation(ReconciliationState expected, long orderId, OffsetDateTime completedAt,
			LocalDate restaurantDate, BigDecimal totalAmount, OffsetDateTime createdAt);

	void finishReconciliation(ReconciliationState expected);

	List<OutboxRow> findPending(int limit);

	List<OutboxRow> findVerificationPending(int limit);

	void markSent(long id, long queuePosition, OffsetDateTime publishedAt);

	void markFailed(long id, long queuePosition, String lastError);

	Optional<OutboxRow> findByOrderId(long orderId);

	OutboxCounts counts();

	record OutboxRow(
			long id,
			long orderId,
			OffsetDateTime completedAt,
			LocalDate restaurantDate,
			BigDecimal totalAmount,
			String status,
			int attempts,
			long queuePosition) {
	}

	record ReconciliationState(boolean active, long generation, long cursorOrderId, long upperOrderId) {
	}

	record OutboxCounts(int pendingCount, int failedCount, int sentCount, OffsetDateTime lastSuccessAt,
			boolean reconciliationInProgress) {
	}

}
