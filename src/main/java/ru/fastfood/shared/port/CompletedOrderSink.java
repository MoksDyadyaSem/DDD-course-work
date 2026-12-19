package ru.fastfood.shared.port;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

public interface CompletedOrderSink {

	void publish(long orderId, OffsetDateTime completedAt, BigDecimal totalAmount);

}
