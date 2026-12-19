package ru.fastfood.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "fastfood.clickhouse")
public class ClickHouseProperties {

	static final int DEFAULT_CONNECT_TIMEOUT_MS = 1000;
	static final int DEFAULT_SOCKET_TIMEOUT_MS = 3000;

	private boolean enabled;

	private String url = "";

	private String username = "";

	private String password = "";

	private int connectTimeoutMs = DEFAULT_CONNECT_TIMEOUT_MS;

	private int socketTimeoutMs = DEFAULT_SOCKET_TIMEOUT_MS;

	public boolean isEnabled() {
		return enabled;
	}

	public void setEnabled(boolean enabled) {
		this.enabled = enabled;
	}

	public String getUrl() {
		return url;
	}

	public void setUrl(String url) {
		this.url = url;
	}

	public String getUsername() {
		return username;
	}

	public void setUsername(String username) {
		this.username = username;
	}

	public String getPassword() {
		return password;
	}

	public void setPassword(String password) {
		this.password = password;
	}

	public int getConnectTimeoutMs() {
		return connectTimeoutMs;
	}

	public void setConnectTimeoutMs(int connectTimeoutMs) {
		this.connectTimeoutMs = connectTimeoutMs;
	}

	public int getSocketTimeoutMs() {
		return socketTimeoutMs;
	}

	public void setSocketTimeoutMs(int socketTimeoutMs) {
		this.socketTimeoutMs = socketTimeoutMs;
	}

	int resolvedConnectTimeoutMs() {
		return connectTimeoutMs > 0 ? connectTimeoutMs : DEFAULT_CONNECT_TIMEOUT_MS;
	}

	int resolvedSocketTimeoutMs() {
		return socketTimeoutMs > 0 ? socketTimeoutMs : DEFAULT_SOCKET_TIMEOUT_MS;
	}

}
