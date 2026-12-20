package ru.fastfood.analytics;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import ru.fastfood.analytics.port.out.CompletedOrderFactStore;

public final class FakeCompletedOrderFactStore implements CompletedOrderFactStore {

	private boolean available = true;
	private boolean failInsert;
	private boolean failLookup;
	private final Set<Long> failedOrderIds = new HashSet<>();
	private final Map<Long, Fact> facts = new LinkedHashMap<>();
	private int insertCalls;
	private int existsCalls;

	public void setAvailable(boolean available) {
		this.available = available;
	}

	public void setFailInsert(boolean failInsert) {
		this.failInsert = failInsert;
	}

	public void setFailLookup(boolean failLookup) {
		this.failLookup = failLookup;
	}

	public void failInsertFor(long orderId) {
		failedOrderIds.add(orderId);
	}

	public int insertCalls() {
		return insertCalls;
	}

	public int existsCalls() {
		return existsCalls;
	}

	public int uniqueOrderCount() {
		return facts.size();
	}

	public void remove(long orderId) {
		facts.remove(orderId);
	}

	@Override
	public boolean available() {
		return available;
	}

	@Override
	public void insert(Fact fact) {
		insertCalls++;
		if (!available || failInsert || failedOrderIds.contains(fact.orderId())) {
			throw new IllegalStateException("ClickHouse insert failed");
		}
		facts.put(fact.orderId(), fact);
	}

	@Override
	public boolean exists(long orderId) {
		existsCalls++;
		if (!available || failLookup) {
			throw new IllegalStateException("ClickHouse lookup failed");
		}
		return facts.containsKey(orderId);
	}

	@Override
	public CompletedOrdersStats query(LocalDate from, LocalDate to) {
		if (!available) {
			throw new IllegalStateException("ClickHouse query failed");
		}
		long count = 0;
		BigDecimal amount = BigDecimal.ZERO.setScale(2);
		for (Fact fact : facts.values()) {
			if (!fact.restaurantDate().isBefore(from) && !fact.restaurantDate().isAfter(to)) {
				count++;
				amount = amount.add(fact.totalAmount());
			}
		}
		return new CompletedOrdersStats(count, amount);
	}

}
