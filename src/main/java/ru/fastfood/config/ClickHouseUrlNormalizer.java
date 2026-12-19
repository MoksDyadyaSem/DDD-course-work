package ru.fastfood.config;

import java.util.Locale;

public final class ClickHouseUrlNormalizer {

	private ClickHouseUrlNormalizer() {
	}

	public static String toJdbcUrl(String raw) {
		if (raw == null || raw.isBlank()) {
			throw new IllegalStateException("ClickHouse is enabled but CLICKHOUSE_URL/CLICKHOUSE_JDBC_URL is empty.");
		}
		String url = raw.trim();
		String lower = url.toLowerCase(Locale.ROOT);
		if (lower.startsWith("jdbc:clickhouse:") || lower.startsWith("jdbc:ch:")) {
			return url;
		}
		if (lower.startsWith("http://")) {
			return "jdbc:clickhouse:" + url;
		}
		if (lower.startsWith("https://")) {
			return "jdbc:clickhouse:" + url;
		}
		throw new IllegalStateException(
				"ClickHouse URL must be jdbc:clickhouse://..., jdbc:ch://..., http://... or https://...");
	}

}
