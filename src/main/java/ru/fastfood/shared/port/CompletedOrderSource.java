package ru.fastfood.shared.port;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Comparator;
import java.util.List;

public interface CompletedOrderSource {

	List<CompletedOrderFact> findCompleted();

	default long maxCompletedOrderId() {
		return findCompleted().stream().mapToLong(CompletedOrderFact::orderId).max().orElse(0);
	}

	default List<CompletedOrderFact> findCompletedAfter(long cursor, long upperBound, int limit) {
		return findCompleted().stream()
				.filter(fact -> fact.orderId() > cursor && fact.orderId() <= upperBound)
				.sorted(Comparator.comparingLong(CompletedOrderFact::orderId))
				.limit(limit)
				.toList();
	}

	record CompletedOrderFact(long orderId, OffsetDateTime completedAt, BigDecimal totalAmount) {
	}

}
