package ru.fastfood.config;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * Builds a PostgreSQL JDBC URL from JDBC_URL or a platform DATABASE_URL.
 * Credentials embedded in the platform URL are moved out of the JDBC URL.
 */
public final class PostgresUrlNormalizer {

	private PostgresUrlNormalizer() {
	}

	public record ResolvedDatasource(String jdbcUrl, String username, String password) {
	}

	public static ResolvedDatasource resolve(String jdbcUrl, String databaseUrl, String dbUser, String dbPassword) {
		String raw = firstNonBlank(jdbcUrl, databaseUrl);
		if (raw == null) {
			throw new IllegalStateException(
					"Profile postgres requires JDBC_URL or DATABASE_URL. Refusing to start without a real PostgreSQL URL.");
		}
		raw = raw.trim();
		if (raw.toLowerCase(Locale.ROOT).startsWith("jdbc:postgresql:")) {
			return new ResolvedDatasource(raw, blankToNull(dbUser), blankToNull(dbPassword));
		}
		return fromPlatformUrl(raw, dbUser, dbPassword);
	}

	private static ResolvedDatasource fromPlatformUrl(String raw, String dbUser, String dbPassword) {
		String candidate = raw;
		String lower = raw.toLowerCase(Locale.ROOT);
		if (lower.startsWith("postgres://")) {
			candidate = "postgresql://" + raw.substring("postgres://".length());
		}
		URI uri;
		try {
			uri = URI.create(candidate);
		}
		catch (IllegalArgumentException ex) {
			throw new IllegalStateException("DATABASE_URL/JDBC_URL is not a valid PostgreSQL URL.", ex);
		}
		if (uri.getScheme() == null || !"postgresql".equalsIgnoreCase(uri.getScheme())) {
			throw new IllegalStateException(
					"Expected JDBC_URL=jdbc:postgresql://... or DATABASE_URL=postgres://... / postgresql://...");
		}
		if (uri.getHost() == null || uri.getHost().isBlank()) {
			throw new IllegalStateException("PostgreSQL URL is missing a host.");
		}
		String username = blankToNull(dbUser);
		String password = blankToNull(dbPassword);
		if (uri.getUserInfo() != null) {
			String[] parts = uri.getUserInfo().split(":", 2);
			if (username == null) {
				username = urlDecode(parts[0]);
			}
			if (password == null && parts.length > 1) {
				password = urlDecode(parts[1]);
			}
		}
		int port = uri.getPort() > 0 ? uri.getPort() : 5432;
		String database = uri.getPath() == null ? "" : uri.getPath().replaceFirst("^/", "");
		if (database.isBlank()) {
			throw new IllegalStateException("PostgreSQL URL is missing a database name.");
		}
		StringBuilder jdbc = new StringBuilder("jdbc:postgresql://")
				.append(uri.getHost())
				.append(':')
				.append(port)
				.append('/')
				.append(database);
		if (uri.getQuery() != null && !uri.getQuery().isBlank()) {
			jdbc.append('?').append(uri.getQuery());
		}
		return new ResolvedDatasource(jdbc.toString(), username, password);
	}

	private static String firstNonBlank(String first, String second) {
		if (first != null && !first.isBlank()) {
			return first;
		}
		if (second != null && !second.isBlank()) {
			return second;
		}
		return null;
	}

	private static String blankToNull(String value) {
		return value == null || value.isBlank() ? null : value;
	}

	private static String urlDecode(String value) {
		return URLDecoder.decode(value, StandardCharsets.UTF_8);
	}

}
