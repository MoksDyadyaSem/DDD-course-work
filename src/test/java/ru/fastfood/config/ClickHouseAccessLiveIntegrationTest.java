package ru.fastfood.config;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;

import org.junit.jupiter.api.Test;

/**
 * Opt-in live check through production {@link ClickHouseAccess}.
 * Skips only when FASTFOOD_TEST_CLICKHOUSE_URL is absent. If the URL is set
 * and ClickHouse is unreachable, the test fails instead of reporting success.
 */
class ClickHouseAccessLiveIntegrationTest {

	@Test
	void productionAccessSelectsOneAgainstLiveClickHouse() throws Exception {
		String url = System.getenv("FASTFOOD_TEST_CLICKHOUSE_URL");
		assumeTrue(url != null && !url.isBlank(),
				"Skipped: set FASTFOOD_TEST_CLICKHOUSE_URL to run the live ClickHouseAccess check");

		ClickHouseProperties properties = new ClickHouseProperties();
		properties.setEnabled(true);
		properties.setUrl(url);
		properties.setUsername(nullToEmpty(System.getenv("FASTFOOD_TEST_CLICKHOUSE_USER")));
		properties.setPassword(nullToEmpty(System.getenv("FASTFOOD_TEST_CLICKHOUSE_PASSWORD")));
		ClickHouseAccess access = new ClickHouseAccess(properties);

		access.ping();
		try (Connection connection = access.openConnection();
				Statement statement = connection.createStatement();
				ResultSet rs = statement.executeQuery("SELECT 1")) {
			assertTrue(rs.next());
		}
	}

	private static String nullToEmpty(String value) {
		return value == null ? "" : value;
	}

}
