package ru.fastfood.inventory.adapter.out.jdbc;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;

final class JdbcSupport {

	static final ZoneId RESTAURANT_ZONE = ZoneId.of("Europe/Moscow");

	private JdbcSupport() {
	}

	static OffsetDateTime offsetDateTime(ResultSet rs, String column) throws SQLException {
		OffsetDateTime value;
		try {
			value = rs.getObject(column, OffsetDateTime.class);
		}
		catch (SQLException ex) {
			Timestamp timestamp = rs.getTimestamp(column);
			if (timestamp == null) {
				return null;
			}
			return timestamp.toInstant().atZone(RESTAURANT_ZONE).toOffsetDateTime();
		}
		if (value == null) {
			return null;
		}
		return value.atZoneSameInstant(RESTAURANT_ZONE).toOffsetDateTime();
	}

	static LocalDate localDate(ResultSet rs, String column) throws SQLException {
		return rs.getObject(column, LocalDate.class);
	}

	static BigDecimal decimal(ResultSet rs, String column) throws SQLException {
		return rs.getBigDecimal(column);
	}

	static Long nullableLong(ResultSet rs, String column) throws SQLException {
		long value = rs.getLong(column);
		return rs.wasNull() ? null : value;
	}
}
