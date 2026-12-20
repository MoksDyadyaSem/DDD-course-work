package ru.fastfood.analytics.application;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;

import org.springframework.stereotype.Service;

import ru.fastfood.analytics.port.in.AnalyticsQueryPort;
import ru.fastfood.analytics.port.in.AnalyticsReportView;
import ru.fastfood.analytics.port.out.CompletedOrderFactStore.CompletedOrdersStats;
import ru.fastfood.analytics.port.out.CompletedOrderFactStore;
import ru.fastfood.shared.BusinessException;
import ru.fastfood.shared.port.RestaurantClock;

/**
 * Analytics read model. Counts and amounts come only from ClickHouse.
 */
@Service
public class AnalyticsQueryHandler implements AnalyticsQueryPort {

	private final CompletedOrderFactStore facts;
	private final RestaurantClock clock;

	public AnalyticsQueryHandler(CompletedOrderFactStore facts, RestaurantClock clock) {
		this.facts = facts;
		this.clock = clock;
	}

	@Override
	public AnalyticsReportView completedOrders(String fromRaw, String toRaw) {
		LocalDate from = parseDate(fromRaw, "from");
		LocalDate to = parseDate(toRaw, "to");
		if (from.isAfter(to)) {
			throw new BusinessException(400, "VALIDATION_ERROR", "Параметр from не может быть позже to");
		}
		if (!facts.available()) {
			throw unavailable();
		}
		try {
			CompletedOrdersStats stats = facts.query(from, to);
			return new AnalyticsReportView(
					from,
					to,
					clock.zone().getId(),
					stats.completedOrderCount(),
					stats.completedOrdersAmount(),
					"Сумма выданных заказов",
					"ClickHouse",
					false);
		}
		catch (RuntimeException ex) {
			throw unavailable();
		}
	}

	private static LocalDate parseDate(String raw, String name) {
		if (raw == null || raw.isBlank()) {
			throw new BusinessException(400, "VALIDATION_ERROR", "Параметр " + name + " обязателен");
		}
		try {
			return LocalDate.parse(raw);
		}
		catch (DateTimeParseException ex) {
			throw new BusinessException(400, "VALIDATION_ERROR", "Некорректная дата " + name);
		}
	}

	private static BusinessException unavailable() {
		return new BusinessException(503, "ANALYTICS_UNAVAILABLE", "Аналитика временно недоступна");
	}

}
