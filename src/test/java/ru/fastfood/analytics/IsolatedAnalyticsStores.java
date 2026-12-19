package ru.fastfood.analytics;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Creates and drops only this test's random PostgreSQL schema and ClickHouse
 * database. Never touches public/user schemas or the shared fact table.
 */
final class IsolatedAnalyticsStores {

	private static final Pattern SAFE_NAME = Pattern.compile("^ff_ait_[a-f0-9]{32}$");

	private final String token;
	private final String postgresSchema;
	private final String clickHouseDatabase;
	private final String postgresUrl;
	private final String postgresUser;
	private final String postgresPassword;
	private final String clickHouseAdminJdbcUrl;
	private final String clickHouseUser;
	private final String clickHousePassword;
	private final String isolatedPostgresJdbcUrl;
	private final String isolatedClickHouseUrl;

	private IsolatedAnalyticsStores(String token, String postgresUrl, String postgresUser, String postgresPassword,
			String clickHouseUrl, String clickHouseUser, String clickHousePassword) {
		this.token = token;
		this.postgresSchema = "ff_ait_" + token;
		this.clickHouseDatabase = "ff_ait_" + token;
		this.postgresUrl = postgresUrl;
		this.postgresUser = postgresUser;
		this.postgresPassword = postgresPassword;
		this.clickHouseUser = clickHouseUser;
		this.clickHousePassword = clickHousePassword;
		this.clickHouseAdminJdbcUrl = clickHouseJdbcUrl(clickHouseUrl, "default");
		this.isolatedPostgresJdbcUrl = withCurrentSchema(toPostgresJdbcUrl(postgresUrl), postgresSchema);
		this.isolatedClickHouseUrl = clickHouseJdbcUrl(clickHouseUrl, clickHouseDatabase);
		requireSafe(postgresSchema);
		requireSafe(clickHouseDatabase);
	}

	static IsolatedAnalyticsStores fromEnvironment() {
		String postgresUrl = required("FASTFOOD_TEST_POSTGRES_URL");
		String clickHouseUrl = required("FASTFOOD_TEST_CLICKHOUSE_URL");
		String token = UUID.randomUUID().toString().replace("-", "");
		return new IsolatedAnalyticsStores(
				token,
				postgresUrl,
				System.getenv("FASTFOOD_TEST_POSTGRES_USER"),
				System.getenv("FASTFOOD_TEST_POSTGRES_PASSWORD"),
				clickHouseUrl,
				System.getenv("FASTFOOD_TEST_CLICKHOUSE_USER"),
				System.getenv("FASTFOOD_TEST_CLICKHOUSE_PASSWORD"));
	}

	void create() {
		try (Connection connection = DriverManager.getConnection(
				toPostgresJdbcUrl(postgresUrl), nullToEmpty(postgresUser), nullToEmpty(postgresPassword));
				Statement statement = connection.createStatement()) {
			statement.execute("CREATE SCHEMA " + postgresSchema);
		}
		catch (Exception ex) {
			throw new IllegalStateException("Could not create isolated PostgreSQL schema", ex);
		}
		try (Connection connection = DriverManager.getConnection(
				clickHouseAdminJdbcUrl, nullToEmpty(clickHouseUser), nullToEmpty(clickHousePassword));
				Statement statement = connection.createStatement()) {
			statement.execute("CREATE DATABASE " + clickHouseDatabase);
		}
		catch (Exception ex) {
			dropQuietly();
			throw new IllegalStateException("Could not create isolated ClickHouse database", ex);
		}
	}

	void dropQuietly() {
		dropPostgresSchema();
		dropClickHouseDatabase();
	}

	private void dropPostgresSchema() {
		if (!SAFE_NAME.matcher(postgresSchema).matches() || !postgresSchema.equals("ff_ait_" + token)) {
			return;
		}
		try (Connection connection = DriverManager.getConnection(
				toPostgresJdbcUrl(postgresUrl), nullToEmpty(postgresUser), nullToEmpty(postgresPassword));
				Statement statement = connection.createStatement()) {
			statement.execute("DROP SCHEMA IF EXISTS " + postgresSchema + " CASCADE");
		}
		catch (Exception ignored) {
			// Leave only this test schema if the server is unreachable.
		}
	}

	private void dropClickHouseDatabase() {
		if (!SAFE_NAME.matcher(clickHouseDatabase).matches() || !clickHouseDatabase.equals("ff_ait_" + token)) {
			return;
		}
		try (Connection connection = DriverManager.getConnection(
				clickHouseAdminJdbcUrl, nullToEmpty(clickHouseUser), nullToEmpty(clickHousePassword));
				Statement statement = connection.createStatement()) {
			statement.execute("DROP DATABASE IF EXISTS " + clickHouseDatabase);
		}
		catch (Exception ignored) {
			// Leave only this test database if ClickHouse is unreachable.
		}
	}

	String postgresSchema() {
		return postgresSchema;
	}

	String isolatedPostgresJdbcUrl() {
		return isolatedPostgresJdbcUrl;
	}

	String isolatedClickHouseUrl() {
		return isolatedClickHouseUrl;
	}

	String clickHouseDatabase() {
		return clickHouseDatabase;
	}

	String postgresUser() {
		return postgresUser;
	}

	String postgresPassword() {
		return postgresPassword;
	}

	static boolean isSafeIsolatedName(String name) {
		return name != null && SAFE_NAME.matcher(name).matches();
	}

	private static String required(String name) {
		String value = System.getenv(name);
		if (value == null || value.isBlank()) {
			throw new IllegalStateException(name + " is required");
		}
		return value.trim();
	}

	private static void requireSafe(String name) {
		if (!SAFE_NAME.matcher(name).matches()) {
			throw new IllegalStateException("Refusing unsafe isolated object name");
		}
	}

	private static String toPostgresJdbcUrl(String raw) {
		String url = raw.trim();
		if (url.startsWith("jdbc:postgresql:")) {
			return url;
		}
		if (url.startsWith("postgres://")) {
			return "jdbc:postgresql://" + url.substring("postgres://".length());
		}
		if (url.startsWith("postgresql://")) {
			return "jdbc:postgresql://" + url.substring("postgresql://".length());
		}
		return url;
	}

	private static String withCurrentSchema(String jdbcUrl, String schema) {
		String separator = jdbcUrl.contains("?") ? "&" : "?";
		return jdbcUrl + separator + "currentSchema=" + schema;
	}

	private static String clickHouseJdbcUrl(String raw, String database) {
		String url = raw.trim();
		String lower = url.toLowerCase(Locale.ROOT);
		if (lower.startsWith("http://") || lower.startsWith("https://")) {
			url = "jdbc:clickhouse:" + url;
			lower = url.toLowerCase(Locale.ROOT);
		}
		if (!lower.startsWith("jdbc:clickhouse:") && !lower.startsWith("jdbc:ch:")) {
			throw new IllegalStateException("FASTFOOD_TEST_CLICKHOUSE_URL is not a ClickHouse URL");
		}
		int scheme = url.indexOf("://");
		if (scheme < 0) {
			throw new IllegalStateException("FASTFOOD_TEST_CLICKHOUSE_URL is missing a host");
		}
		int path = url.indexOf('/', scheme + 3);
		int query = url.indexOf('?', scheme + 3);
		String prefix = path < 0 ? url : url.substring(0, path);
		String suffix = query < 0 ? "" : url.substring(query);
		return prefix + "/" + database + suffix;
	}

	private static String nullToEmpty(String value) {
		return value == null ? "" : value;
	}

}
