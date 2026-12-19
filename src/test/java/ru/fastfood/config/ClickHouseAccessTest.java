package ru.fastfood.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Properties;

import org.junit.jupiter.api.Test;

class ClickHouseAccessTest {

	@Test
	void disabledIntegrationFailsClosed() {
		ClickHouseProperties properties = new ClickHouseProperties();
		properties.setEnabled(false);
		ClickHouseAccess access = new ClickHouseAccess(properties);
		ClickHouseUnavailableException ex = assertThrows(ClickHouseUnavailableException.class, access::openConnection);
		assertTrue(ex.getMessage().contains("disabled"));
	}

	@Test
	void enabledWithoutUrlFailsClosed() {
		ClickHouseProperties properties = new ClickHouseProperties();
		properties.setEnabled(true);
		properties.setUrl("");
		ClickHouseAccess access = new ClickHouseAccess(properties);
		assertThrows(ClickHouseUnavailableException.class, access::openConnection);
	}

	@Test
	void defaultTimeoutsAreAppliedWithoutDroppingCredentials() {
		ClickHouseProperties properties = new ClickHouseProperties();
		properties.setUsername("analytics");
		properties.setPassword("secret-value");
		ClickHouseAccess access = new ClickHouseAccess(properties);
		Properties connection = access.connectionProperties("jdbc:clickhouse:https://ch.example:8443/default?ssl=true");
		assertEquals("analytics", connection.getProperty("user"));
		assertEquals("secret-value", connection.getProperty("password"));
		assertEquals("1000", connection.getProperty(ClickHouseAccess.connectTimeoutProperty()));
		assertEquals("3000", connection.getProperty("socket_timeout"));
		assertFalse(connection.containsKey(
				ClickHouseAccess.driverUsesV2() ? "connect_timeout" : "connection_timeout"));
	}

	@Test
	void timeoutOverridesAreApplied() {
		ClickHouseProperties properties = new ClickHouseProperties();
		properties.setConnectTimeoutMs(250);
		properties.setSocketTimeoutMs(750);
		ClickHouseAccess access = new ClickHouseAccess(properties);
		Properties connection = access.connectionProperties("jdbc:clickhouse://127.0.0.1:8123/default");
		assertEquals("250", connection.getProperty(ClickHouseAccess.connectTimeoutProperty()));
		assertEquals("750", connection.getProperty("socket_timeout"));
	}

	@Test
	void urlTimeoutsAndTlsQueryArePreserved() {
		ClickHouseProperties properties = new ClickHouseProperties();
		properties.setConnectTimeoutMs(1000);
		properties.setSocketTimeoutMs(3000);
		ClickHouseAccess access = new ClickHouseAccess(properties);
		String url = "jdbc:clickhouse:https://ch.example:8443/default?ssl=true&connect_timeout=1500&socket_timeout=2500";
		Properties connection = access.connectionProperties(url);
		assertFalse(connection.containsKey("connect_timeout"));
		assertFalse(connection.containsKey("connection_timeout"));
		assertFalse(connection.containsKey("socket_timeout"));
		assertEquals("jdbc:clickhouse:https://ch.example:8443/default?ssl=true&connect_timeout=1500&socket_timeout=2500",
				ClickHouseUrlNormalizer.toJdbcUrl("https://ch.example:8443/default?ssl=true&connect_timeout=1500&socket_timeout=2500"));
	}

	@Test
	void unavailableMessagesDoNotExposePassword() {
		ClickHouseProperties properties = new ClickHouseProperties();
		properties.setEnabled(true);
		properties.setUrl("http://127.0.0.1:1");
		properties.setUsername("analytics");
		properties.setPassword("secret-value");
		ClickHouseAccess access = new ClickHouseAccess(properties);
		ClickHouseUnavailableException ex = assertThrows(ClickHouseUnavailableException.class, access::ping);
		assertFalse(ex.getMessage().contains("secret-value"));
		assertFalse(String.valueOf(ex.getCause()).contains("secret-value"));
	}

}
