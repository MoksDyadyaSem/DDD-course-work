package ru.fastfood.analytics.adapter.out.clickhouse;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;

import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import ru.fastfood.analytics.port.out.CompletedOrderFactStore;
import ru.fastfood.config.ClickHouseAccess;
import ru.fastfood.shared.port.RestaurantClock;

@Component
public class ClickHouseCompletedOrderFactStore implements CompletedOrderFactStore {

	private static final ZoneId MOSCOW = ZoneId.of("Europe/Moscow");

	private final ClickHouseAccess clickHouseAccess;
	private final RestaurantClock clock;
	private final String createTableSql;
	private volatile boolean schemaReady;

	public ClickHouseCompletedOrderFactStore(ClickHouseAccess clickHouseAccess, RestaurantClock clock) {
		this.clickHouseAccess = clickHouseAccess;
		this.clock = clock;
		this.createTableSql = loadCreateTableSql();
	}

	@Override
	public boolean available() {
		if (!clickHouseAccess.isEnabled()) {
			return false;
		}
		try {
			clickHouseAccess.ping();
			ensureSchema();
			return true;
		}
		catch (RuntimeException ex) {
			schemaReady = false;
			return false;
		}
	}

	@Override
	public void insert(Fact fact) {
		ensureSchema();
		try (Connection connection = clickHouseAccess.openConnection();
				PreparedStatement ps = connection.prepareStatement(
						"""
						INSERT INTO completed_order_fact
						    (order_id, completed_at, restaurant_date, total_amount, ingested_at)
						VALUES (?, ?, ?, ?, ?)
						""")) {
			ps.setLong(1, fact.orderId());
			ps.setObject(2, toMoscow(fact.completedAt()));
			ps.setDate(3, Date.valueOf(fact.restaurantDate()));
			ps.setBigDecimal(4, fact.totalAmount());
			ps.setObject(5, toMoscow(fact.ingestedAt()));
			ps.executeUpdate();
		}
		catch (SQLException ex) {
			schemaReady = false;
			throw new IllegalStateException("ClickHouse insert failed", ex);
		}
	}

	@Override
	public boolean exists(long orderId) {
		ensureSchema();
		try (Connection connection = clickHouseAccess.openConnection();
				PreparedStatement ps = connection.prepareStatement(
						"SELECT order_id FROM completed_order_fact FINAL WHERE order_id = ? LIMIT 1")) {
			ps.setLong(1, orderId);
			try (ResultSet rs = ps.executeQuery()) {
				return rs.next();
			}
		}
		catch (SQLException ex) {
			schemaReady = false;
			throw new IllegalStateException("ClickHouse lookup failed", ex);
		}
	}

	@Override
	public CompletedOrdersStats query(LocalDate from, LocalDate to) {
		ensureSchema();
		try (Connection connection = clickHouseAccess.openConnection();
				PreparedStatement ps = connection.prepareStatement(
						"""
						SELECT count() AS completed_order_count,
						       sum(total_amount) AS completed_orders_amount
						FROM completed_order_fact FINAL
						WHERE restaurant_date >= ? AND restaurant_date <= ?
						""")) {
			ps.setDate(1, Date.valueOf(from));
			ps.setDate(2, Date.valueOf(to));
			try (ResultSet rs = ps.executeQuery()) {
				if (!rs.next()) {
					return new CompletedOrdersStats(0, BigDecimal.ZERO.setScale(2));
				}
				long count = readCount(rs);
				BigDecimal amount = rs.getBigDecimal("completed_orders_amount");
				if (amount == null) {
					amount = BigDecimal.ZERO;
				}
				return new CompletedOrdersStats(count, amount.setScale(2, RoundingMode.HALF_UP));
			}
		}
		catch (SQLException ex) {
			schemaReady = false;
			throw new IllegalStateException("ClickHouse query failed", ex);
		}
	}

	private void ensureSchema() {
		if (schemaReady) {
			return;
		}
		synchronized (this) {
			if (schemaReady) {
				return;
			}
			try (Connection connection = clickHouseAccess.openConnection();
					Statement statement = connection.createStatement()) {
				statement.execute(createTableSql);
				schemaReady = true;
			}
			catch (SQLException ex) {
				throw new IllegalStateException("ClickHouse schema is unavailable", ex);
			}
		}
	}

	private static long readCount(ResultSet rs) throws SQLException {
		Object value = rs.getObject("completed_order_count");
		if (value instanceof Number number) {
			return number.longValue();
		}
		return rs.getLong("completed_order_count");
	}

	private OffsetDateTime toMoscow(OffsetDateTime value) {
		return value.atZoneSameInstant(clock.zone() == null ? MOSCOW : clock.zone()).toOffsetDateTime();
	}

	private static String loadCreateTableSql() {
		ClassPathResource resource = new ClassPathResource("clickhouse/V1__completed_order_fact.sql");
		try (InputStream in = resource.getInputStream()) {
			return new String(in.readAllBytes(), StandardCharsets.UTF_8);
		}
		catch (IOException ex) {
			throw new IllegalStateException("ClickHouse schema resource is missing", ex);
		}
	}

}
