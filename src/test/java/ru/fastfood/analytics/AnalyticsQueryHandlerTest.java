package ru.fastfood.analytics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import ru.fastfood.analytics.application.AnalyticsQueryHandler;
import ru.fastfood.analytics.port.in.AnalyticsReportView;
import ru.fastfood.analytics.port.out.CompletedOrderFactStore.Fact;
import ru.fastfood.orders.FixedRestaurantClock;
import ru.fastfood.shared.BusinessException;

class AnalyticsQueryHandlerTest {

	private FakeCompletedOrderFactStore facts;
	private AnalyticsQueryHandler queries;

	@BeforeEach
	void setUp() {
		facts = new FakeCompletedOrderFactStore();
		queries = new AnalyticsQueryHandler(facts,
				new FixedRestaurantClock(OffsetDateTime.parse("2026-12-19T15:04:05+03:00")));
	}

	@Test
	void reportReadsClickHouseFactsOnly() {
		facts.insert(new Fact(7, OffsetDateTime.parse("2026-12-19T13:10:00+03:00"), LocalDate.parse("2026-12-19"),
				new BigDecimal("740.00"), OffsetDateTime.parse("2026-12-19T13:10:02+03:00")));
		facts.insert(new Fact(7, OffsetDateTime.parse("2026-12-19T13:10:00+03:00"), LocalDate.parse("2026-12-19"),
				new BigDecimal("740.00"), OffsetDateTime.parse("2026-12-19T13:10:05+03:00")));

		AnalyticsReportView report = queries.completedOrders("2026-12-19", "2026-12-19");
		assertEquals(1, report.completedOrderCount());
		assertEquals(new BigDecimal("740.00"), report.completedOrdersAmount());
		assertEquals("Сумма выданных заказов", report.amountCaption());
		assertEquals("ClickHouse", report.source());
		assertFalse(report.revenue());
		assertEquals("Europe/Moscow", report.timezone());
	}

	@Test
	void unavailableClickHouseReturns503WithoutFakeAmount() {
		facts.setAvailable(false);
		BusinessException ex = assertThrows(BusinessException.class,
				() -> queries.completedOrders("2026-12-01", "2026-12-19"));
		assertEquals(503, ex.getStatus());
		assertEquals("ANALYTICS_UNAVAILABLE", ex.getCode());
	}

	@Test
	void invalidPeriodIsRejected() {
		BusinessException missing = assertThrows(BusinessException.class, () -> queries.completedOrders(null, "2026-12-19"));
		BusinessException order = assertThrows(BusinessException.class,
				() -> queries.completedOrders("2026-12-19", "2026-12-01"));
		assertEquals(400, missing.getStatus());
		assertEquals(400, order.getStatus());
	}

}
