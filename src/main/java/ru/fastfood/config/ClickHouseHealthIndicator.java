package ru.fastfood.config;

import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.stereotype.Component;

@Component
public class ClickHouseHealthIndicator implements HealthIndicator {

	private final ClickHouseAccess clickHouseAccess;

	public ClickHouseHealthIndicator(ClickHouseAccess clickHouseAccess) {
		this.clickHouseAccess = clickHouseAccess;
	}

	@Override
	public Health health() {
		if (!clickHouseAccess.isEnabled()) {
			return Health.unknown().withDetail("clickhouse", "disabled").build();
		}
		try {
			clickHouseAccess.ping();
			return Health.up().build();
		}
		catch (RuntimeException ex) {
			return Health.down().withDetail("error", ex.getClass().getSimpleName()).build();
		}
	}

}
