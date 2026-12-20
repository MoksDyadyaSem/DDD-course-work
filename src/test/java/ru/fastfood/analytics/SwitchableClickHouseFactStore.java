package ru.fastfood.analytics;

import java.time.LocalDate;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

import ru.fastfood.analytics.adapter.out.clickhouse.ClickHouseCompletedOrderFactStore;
import ru.fastfood.analytics.port.out.CompletedOrderFactStore;

/**
 * Application-level stand-in for a ClickHouse outage. Delegates to the real
 * production adapter when enabled. This does not stop the ClickHouse process.
 */
public final class SwitchableClickHouseFactStore implements CompletedOrderFactStore {

	private final ClickHouseCompletedOrderFactStore real;
	private volatile boolean analyticsReachable;
	private volatile boolean failLookup;
	private final Set<Long> failedInserts = ConcurrentHashMap.newKeySet();
	private volatile long pausedOrderId = -1;
	private volatile CountDownLatch lookupEntered;
	private volatile CountDownLatch lookupRelease;

	public SwitchableClickHouseFactStore(ClickHouseCompletedOrderFactStore real) {
		this.real = real;
	}

	public void simulateOutage() {
		analyticsReachable = false;
	}

	public void restore() {
		analyticsReachable = true;
	}

	public boolean simulatedOutage() {
		return !analyticsReachable;
	}

	public void failLookups(boolean fail) {
		failLookup = fail;
	}

	public void failInsertFor(long orderId) {
		failedInserts.add(orderId);
	}

	public void pauseLookup(long orderId, CountDownLatch entered, CountDownLatch release) {
		lookupEntered = entered;
		lookupRelease = release;
		pausedOrderId = orderId;
	}

	public void clearFailures() {
		failLookup = false;
		failedInserts.clear();
		pausedOrderId = -1;
	}

	@Override
	public boolean available() {
		return analyticsReachable && real.available();
	}

	@Override
	public void insert(Fact fact) {
		requireReachable();
		if (failedInserts.contains(fact.orderId())) {
			throw new IllegalStateException("Simulated per-order failure");
		}
		real.insert(fact);
	}

	@Override
	public boolean exists(long orderId) {
		requireReachable();
		if (failLookup) {
			throw new IllegalStateException("Simulated lookup failure");
		}
		if (orderId == pausedOrderId) {
			lookupEntered.countDown();
			try {
				if (!lookupRelease.await(10, TimeUnit.SECONDS)) {
					throw new IllegalStateException("Simulated lookup timed out");
				}
			}
			catch (InterruptedException ex) {
				Thread.currentThread().interrupt();
				throw new IllegalStateException("Simulated lookup interrupted", ex);
			}
		}
		return real.exists(orderId);
	}

	@Override
	public CompletedOrdersStats query(LocalDate from, LocalDate to) {
		requireReachable();
		return real.query(from, to);
	}

	private void requireReachable() {
		if (!analyticsReachable) {
			throw new IllegalStateException("Simulated ClickHouse outage");
		}
	}

}
