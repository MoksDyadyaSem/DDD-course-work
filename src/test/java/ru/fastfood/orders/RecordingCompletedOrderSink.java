package ru.fastfood.orders;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

import ru.fastfood.shared.port.CompletedOrderSink;

public final class RecordingCompletedOrderSink implements CompletedOrderSink {

	private final List<Published> published = new ArrayList<>();
	private boolean clickHouseTouched;

	@Override
	public void publish(long orderId, OffsetDateTime completedAt, BigDecimal totalAmount) {
		published.add(new Published(orderId, completedAt, totalAmount));
	}

	public List<Published> published() {
		return List.copyOf(published);
	}

	public boolean clickHouseTouched() {
		return clickHouseTouched;
	}

	public record Published(long orderId, OffsetDateTime completedAt, BigDecimal totalAmount) {
	}

}
