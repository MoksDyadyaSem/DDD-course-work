package ru.fastfood.analytics.adapter.out.jdbc;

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
        switch (value) {
            case null -> {
                return null;
            }
            case OffsetDateTime offsetDateTime -> {
                return offsetDateTime;
            }
            case ZonedDateTime zonedDateTime -> {
                return zonedDateTime.toOffsetDateTime();
            }
            case Instant instant -> {
                return instant.atOffset(ZoneOffset.UTC);
            }
            case Timestamp timestamp -> {
                return timestamp.toInstant().atOffset(ZoneOffset.UTC);
            }
            default -> {
            }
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
			return localDateTime.atOffset(ZoneOffset.UTC);
		}
		throw new SQLException("Unsupported timestamp type for " + column + ": " + value.getClass().getName());
	}

}
