package ru.fastfood.analytics.port.in;

public interface AnalyticsQueryPort {

	AnalyticsReportView completedOrders(String fromRaw, String toRaw);

}
