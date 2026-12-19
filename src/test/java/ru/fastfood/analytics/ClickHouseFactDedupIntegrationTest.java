package ru.fastfood.analytics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Date;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.UUID;

import org.junit.jupiter.api.Test;

/**
 * Opt-in live ClickHouse check. Runs only when FASTFOOD_TEST_CLICKHOUSE_URL is set.
 * Uses a private table and unique order ids. Does not truncate shared tables
 * and does not stop ClickHouse.
 */
class ClickHouseFactDedupIntegrationTest {

	@Test
	void duplicateOrderIdDoesNotIncreaseFinalCountOrAmount() throws Exception {
		String url = System.getenv("FASTFOOD_TEST_CLICKHOUSE_URL");
		assumeTrue(url != null && !url.isBlank(),
				"Skipped: set FASTFOOD_TEST_CLICKHOUSE_URL to run the live ClickHouse dedup check");
		String user = System.getenv("FASTFOOD_TEST_CLICKHOUSE_USER");
		String password = System.getenv("FASTFOOD_TEST_CLICKHOUSE_PASSWORD");
		String jdbcUrl = toJdbcUrl(url);
		String table = "completed_order_fact_it_" + UUID.randomUUID().toString().replace("-", "");
		long orderId = 8_000_000_000L + Math.abs(UUID.randomUUID().getMostSignificantBits() % 1_000_000L);

		try (Connection connection = DriverManager.getConnection(jdbcUrl, nullToEmpty(user), nullToEmpty(password))) {
			try (Statement statement = connection.createStatement()) {
				statement.execute(
						"""
						CREATE TABLE IF NOT EXISTS %s
						(
						    order_id Int64,
						    completed_at DateTime64(3, 'Europe/Moscow'),
						    restaurant_date Date,
						    total_amount Decimal(12, 2),
						    ingested_at DateTime64(3, 'Europe/Moscow')
						)
						ENGINE = ReplacingMergeTree(ingested_at)
						ORDER BY order_id
						""".formatted(table));
			}
			insert(connection, table, orderId, "2026-12-19T21:30:00+03:00", LocalDate.parse("2026-12-19"),
					new BigDecimal("740.00"), "2026-12-19T21:30:01+03:00");
			insert(connection, table, orderId, "2026-12-19T21:30:00+03:00", LocalDate.parse("2026-12-19"),
					new BigDecimal("740.00"), "2026-12-19T21:30:05+03:00");
			insert(connection, table, orderId + 1, "2026-12-20T00:30:00+03:00", LocalDate.parse("2026-12-20"),
					new BigDecimal("350.00"), "2026-12-20T00:30:01+03:00");

			try (PreparedStatement ps = connection.prepareStatement(
					"SELECT count() AS cnt, sum(total_amount) AS amount FROM " + table
							+ " FINAL WHERE restaurant_date >= ? AND restaurant_date <= ?")) {
				ps.setDate(1, Date.valueOf(LocalDate.parse("2026-12-19")));
				ps.setDate(2, Date.valueOf(LocalDate.parse("2026-12-19")));
				try (ResultSet rs = ps.executeQuery()) {
					rs.next();
					assertEquals(1L, ((Number) rs.getObject("cnt")).longValue());
					assertEquals(new BigDecimal("740.00"), rs.getBigDecimal("amount").setScale(2));
				}
			}

			try (PreparedStatement ps = connection.prepareStatement(
					"SELECT count() AS cnt FROM " + table + " FINAL WHERE order_id = ?")) {
				ps.setLong(1, orderId);
				try (ResultSet rs = ps.executeQuery()) {
					rs.next();
					assertEquals(1L, ((Number) rs.getObject("cnt")).longValue());
				}
			}

			try (PreparedStatement ps = connection.prepareStatement(
					"SELECT count() AS cnt, sum(total_amount) AS amount FROM " + table
							+ " FINAL WHERE restaurant_date >= ? AND restaurant_date <= ?")) {
				ps.setDate(1, Date.valueOf(LocalDate.parse("2026-12-20")));
				ps.setDate(2, Date.valueOf(LocalDate.parse("2026-12-20")));
				try (ResultSet rs = ps.executeQuery()) {
					rs.next();
					assertEquals(1L, ((Number) rs.getObject("cnt")).longValue());
					assertEquals(new BigDecimal("350.00"), rs.getBigDecimal("amount").setScale(2));
				}
			}
		}
		finally {
			try (Connection connection = DriverManager.getConnection(jdbcUrl, nullToEmpty(user), nullToEmpty(password));
					Statement statement = connection.createStatement()) {
				statement.execute("DROP TABLE IF EXISTS " + table);
			}
			catch (Exception ignored) {
				// Leave the private table if ClickHouse became unreachable; never touch shared tables.
			}
		}
	}

	private static void insert(Connection connection, String table, long orderId, String completedAt,
			LocalDate restaurantDate, BigDecimal amount, String ingestedAt) throws Exception {
		try (PreparedStatement ps = connection.prepareStatement(
				"INSERT INTO " + table
						+ " (order_id, completed_at, restaurant_date, total_amount, ingested_at) VALUES (?, ?, ?, ?, ?)")) {
			ps.setLong(1, orderId);
			ps.setObject(2, java.time.OffsetDateTime.parse(completedAt));
			ps.setDate(3, Date.valueOf(restaurantDate));
			ps.setBigDecimal(4, amount);
			ps.setObject(5, java.time.OffsetDateTime.parse(ingestedAt));
			ps.executeUpdate();
		}
	}

	private static String toJdbcUrl(String raw) {
		String url = raw.trim();
		if (url.startsWith("jdbc:")) {
			return url;
		}
		if (url.startsWith("http://") || url.startsWith("https://")) {
			return "jdbc:clickhouse:" + url;
		}
		return url;
	}

	private static String nullToEmpty(String value) {
		return value == null ? "" : value;
	}

}
