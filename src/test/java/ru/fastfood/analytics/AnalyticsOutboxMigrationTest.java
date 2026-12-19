package ru.fastfood.analytics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.OffsetDateTime;
import java.util.UUID;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;

class AnalyticsOutboxMigrationTest {

	@Test
	void upgradesExistingRowsOnH2() throws Exception {
		String url = "jdbc:h2:mem:upgrade_" + token()
				+ ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1";
		verifyUpgrade(url, "sa", "", 3);
		verifyUpgrade(url, "sa", "", 4);
	}

	@Test
	void upgradesExistingRowsOnPostgres() throws Exception {
		String url = System.getenv("FASTFOOD_TEST_POSTGRES_URL");
		assumeTrue(url != null && !url.isBlank());
		verifyUpgrade(url, value("FASTFOOD_TEST_POSTGRES_USER"), value("FASTFOOD_TEST_POSTGRES_PASSWORD"), 3);
		verifyUpgrade(url, value("FASTFOOD_TEST_POSTGRES_USER"), value("FASTFOOD_TEST_POSTGRES_PASSWORD"), 4);
	}

	private void verifyUpgrade(String url, String user, String password, int version) throws Exception {
		String schema = "ff_upgrade_" + token();
		try {
			Flyway.configure().dataSource(url, user, password).schemas(schema).defaultSchema(schema)
					.target(Integer.toString(version)).load().migrate();
			int originalCount = version == 4 ? 4 : 3;
			try (Connection connection = DriverManager.getConnection(url, user, password)) {
				connection.setSchema(schema);
				for (int i = 1; i <= originalCount; i++) {
					insertRow(connection, i, new String[] { "NEW", "FAILED", "SENT", "VERIFY" }[i - 1]);
				}
			}
			Flyway.configure().dataSource(url, user, password).schemas(schema).defaultSchema(schema).load().migrate();
			try (Connection connection = DriverManager.getConnection(url, user, password);
					Statement statement = connection.createStatement()) {
				connection.setSchema(schema);
				try (ResultSet rs = statement.executeQuery(
						"SELECT COUNT(*), COUNT(DISTINCT queue_position), MAX(queue_position) FROM analytics_outbox")) {
					rs.next();
					assertEquals(originalCount, rs.getInt(1));
					assertEquals(originalCount, rs.getInt(2));
					long previousMaximum = rs.getLong(3);
					insertRow(connection, originalCount + 1, "NEW");
					try (ResultSet added = statement.executeQuery(
							"SELECT queue_position FROM analytics_outbox WHERE order_id = " + (originalCount + 1))) {
						added.next();
						assertTrue(added.getLong(1) > previousMaximum);
					}
				}
				assertEquals(1, statement.executeUpdate("UPDATE analytics_outbox SET status = 'RECHECK' WHERE order_id = 3"));
				try (ResultSet rs = statement.executeQuery("SELECT active FROM analytics_reconciliation WHERE id = 1")) {
					assertTrue(rs.next());
					assertEquals(false, rs.getBoolean(1));
				}
			}
		}
		finally {
			try (Connection connection = DriverManager.getConnection(url, user, password);
					Statement statement = connection.createStatement()) {
				statement.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
			}
		}
	}

	private void insertRow(Connection connection, int id, String status) throws Exception {
		OffsetDateTime now = OffsetDateTime.parse("2026-12-19T13:10:02Z");
		try (PreparedStatement order = connection.prepareStatement(
				"INSERT INTO customer_order (id, status, total_amount, created_at, completed_at) "
						+ "VALUES (?, 'COMPLETED', 350, ?, ?)");
				PreparedStatement outbox = connection.prepareStatement(
						"INSERT INTO analytics_outbox (order_id, event_type, completed_at, restaurant_date, "
								+ "total_amount, status, attempts, created_at) "
								+ "VALUES (?, 'CustomerOrderCompleted', ?, ?, 350, ?, 0, ?)")) {
			order.setInt(1, id);
			order.setObject(2, now);
			order.setObject(3, now);
			order.executeUpdate();
			outbox.setInt(1, id);
			outbox.setObject(2, now);
			outbox.setObject(3, now.toLocalDate());
			outbox.setString(4, status);
			outbox.setObject(5, now);
			outbox.executeUpdate();
		}
	}

	private static String token() {
		return UUID.randomUUID().toString().replace("-", "");
	}

	private static String value(String name) {
		String value = System.getenv(name);
		return value == null ? "" : value;
	}

}
