package ru.fastfood.analytics.application;

import java.math.BigDecimal;
import java.time.LocalDate;

public record AnalyticsReportView(
		LocalDate from,
		LocalDate to,
		String timezone,
		long completedOrderCount,
		BigDecimal completedOrdersAmount,
		String amountCaption,
		String source,
		boolean revenue) {
}
