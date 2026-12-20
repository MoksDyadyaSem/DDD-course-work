package ru.fastfood.orders.adapter.out.jdbc;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;

final class JdbcTime {

	private JdbcTime() {
	}

	static OffsetDateTime read(ResultSet rs, String column) throws SQLException {
		Object value = rs.getObject(column);
		if (value == null) {
			return null;
		}
		if (value instanceof OffsetDateTime offsetDateTime) {
			return offsetDateTime;
		}
		if (value instanceof ZonedDateTime zonedDateTime) {
			return zonedDateTime.toOffsetDateTime();
		}
		if (value instanceof Instant instant) {
			return instant.atOffset(ZoneOffset.UTC);
		}
		if (value instanceof Timestamp timestamp) {
			return timestamp.toInstant().atOffset(ZoneOffset.UTC);
		}
		try {
			OffsetDateTime typed = rs.getObject(column, OffsetDateTime.class);
			if (typed != null) {
				return typed;
			}
		}
		catch (SQLException ignored) {
			// Driver may not expose OffsetDateTime; fall through to Timestamp.
		}
		Timestamp timestamp = rs.getTimestamp(column);
		if (timestamp != null) {
			return timestamp.toInstant().atOffset(ZoneOffset.UTC);
		}
		if (value instanceof LocalDateTime localDateTime) {
			// Last resort: treat the wall clock as UTC only after Timestamp conversion failed.
			// Callers that need the restaurant calendar date must convert the instant with Europe/Moscow.
			return localDateTime.atOffset(ZoneOffset.UTC);
		}
		throw new SQLException("Unsupported timestamp type for " + column + ": " + value.getClass().getName());
	}

}
