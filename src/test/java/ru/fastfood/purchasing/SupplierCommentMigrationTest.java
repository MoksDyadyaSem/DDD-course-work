package ru.fastfood.purchasing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.UUID;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;

class SupplierCommentMigrationTest {

	@Test
	void upgradesExistingOrdersOnH2() throws Exception {
		verifyUpgrade("jdbc:h2:mem:comments_" + token()
				+ ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1", "sa", "");
	}

	@Test
	void upgradesExistingOrdersOnPostgres() throws Exception {
		String url = System.getenv("FASTFOOD_TEST_POSTGRES_URL");
		assumeTrue(url != null && !url.isBlank());
		verifyUpgrade(url, value("FASTFOOD_TEST_POSTGRES_USER"), value("FASTFOOD_TEST_POSTGRES_PASSWORD"));
	}

	private void verifyUpgrade(String url, String user, String password) throws Exception {
		String schema = "ff_comment_" + token();
		try {
			Flyway.configure().dataSource(url, user, password).schemas(schema).defaultSchema(schema)
					.target("5").load().migrate();
			try (Connection connection = DriverManager.getConnection(url, user, password);
					Statement statement = connection.createStatement()) {
				connection.setSchema(schema);
				statement.executeUpdate("INSERT INTO supply_order (id, supplier_id, status, send_key, created_at) "
						+ "VALUES (101, (SELECT MIN(id) FROM supplier), 'CONFIRMED', 'legacy', CURRENT_TIMESTAMP)");
				statement.executeUpdate("INSERT INTO delivery (id, supply_order_id, status, created_at) "
						+ "VALUES (201, 101, 'EXPECTED', CURRENT_TIMESTAMP)");
			}
			Flyway.configure().dataSource(url, user, password).schemas(schema).defaultSchema(schema).load().migrate();
			try (Connection connection = DriverManager.getConnection(url, user, password);
					Statement statement = connection.createStatement()) {
				connection.setSchema(schema);
				try (ResultSet rs = statement.executeQuery(
						"SELECT o.status, o.send_key, o.response_comment, d.status AS delivery_status "
								+ "FROM supply_order o JOIN delivery d ON d.supply_order_id = o.id WHERE o.id = 101")) {
					assertTrue(rs.next());
					assertEquals("CONFIRMED", rs.getString("status"));
					assertEquals("legacy", rs.getString("send_key"));
					assertNull(rs.getString("response_comment"));
					assertEquals("EXPECTED", rs.getString("delivery_status"));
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

	private static String token() {
		return UUID.randomUUID().toString().replace("-", "");
	}

	private static String value(String name) {
		String value = System.getenv(name);
		return value == null ? "" : value;
	}
}
