package ru.fastfood.config;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Properties;

import org.springframework.stereotype.Component;

/**
 * ClickHouse access for analytics modules. Disabled or unreachable integration
 * fails closed: callers get an error instead of an empty successful result.
 */
@Component
public class ClickHouseAccess {

	static final String PROP_USER = "user";
	static final String PROP_PASSWORD = "password";
	static final String PROP_CONNECT_TIMEOUT_V1 = "connect_timeout";
	static final String PROP_CONNECT_TIMEOUT_V2 = "connection_timeout";
	static final String PROP_SOCKET_TIMEOUT = "socket_timeout";

	private final ClickHouseProperties properties;

	public ClickHouseAccess(ClickHouseProperties properties) {
		this.properties = properties;
	}

	public boolean isEnabled() {
		return properties.isEnabled();
	}

	public Connection openConnection() {
		if (!properties.isEnabled()) {
			throw new ClickHouseUnavailableException(
					"ClickHouse integration is disabled. Configure CLICKHOUSE_URL and FASTFOOD_CLICKHOUSE_ENABLED=true.");
		}
		String jdbcUrl;
		try {
			jdbcUrl = ClickHouseUrlNormalizer.toJdbcUrl(properties.getUrl());
		}
		catch (IllegalStateException ex) {
			throw new ClickHouseUnavailableException("ClickHouse is enabled but the URL is not usable.", ex);
		}
		try {
			return DriverManager.getConnection(jdbcUrl, connectionProperties(jdbcUrl));
		}
		catch (SQLException ex) {
			throw new ClickHouseUnavailableException("ClickHouse connection failed.", ex);
		}
	}

	public void ping() {
		try (Connection connection = openConnection(); Statement statement = connection.createStatement()) {
			statement.execute("SELECT 1");
		}
		catch (SQLException ex) {
			throw new ClickHouseUnavailableException("ClickHouse ping failed.", ex);
		}
	}

	Properties connectionProperties(String jdbcUrl) {
		Properties props = new Properties();
		props.setProperty(PROP_USER, nullToEmpty(properties.getUsername()));
		props.setProperty(PROP_PASSWORD, nullToEmpty(properties.getPassword()));
		if (!urlHasConnectTimeout(jdbcUrl)) {
			props.setProperty(connectTimeoutProperty(), Integer.toString(properties.resolvedConnectTimeoutMs()));
		}
		if (!urlHasProperty(jdbcUrl, PROP_SOCKET_TIMEOUT)) {
			props.setProperty(PROP_SOCKET_TIMEOUT, Integer.toString(properties.resolvedSocketTimeoutMs()));
		}
		return props;
	}

	static String connectTimeoutProperty() {
		return driverUsesV2() ? PROP_CONNECT_TIMEOUT_V2 : PROP_CONNECT_TIMEOUT_V1;
	}

	static boolean driverUsesV2() {
		try {
			return com.clickhouse.jdbc.ClickHouseDriver.isV2();
		}
		catch (Throwable ignored) {
			return true;
		}
	}

	static boolean urlHasConnectTimeout(String jdbcUrl) {
		return urlHasProperty(jdbcUrl, PROP_CONNECT_TIMEOUT_V1) || urlHasProperty(jdbcUrl, PROP_CONNECT_TIMEOUT_V2);
	}

	static boolean urlHasProperty(String jdbcUrl, String key) {
		if (jdbcUrl == null) {
			return false;
		}
		int queryStart = jdbcUrl.indexOf('?');
		if (queryStart < 0 || queryStart == jdbcUrl.length() - 1) {
			return false;
		}
		String query = jdbcUrl.substring(queryStart + 1);
		for (String part : query.split("&")) {
			int eq = part.indexOf('=');
			String name = eq < 0 ? part : part.substring(0, eq);
			if (key.equalsIgnoreCase(name.trim())) {
				return true;
			}
		}
		return false;
	}

	private static String nullToEmpty(String value) {
		return value == null ? "" : value;
	}

}
