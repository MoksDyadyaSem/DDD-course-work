package ru.fastfood.orders.adapter.out.jdbc;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;

import ru.fastfood.shared.port.CompletedOrderSource;
import ru.fastfood.shared.port.CompletedOrderSource.CompletedOrderFact;

@SpringBootTest(properties = {
		"fastfood.clickhouse.enabled=false",
		"fastfood.analytics.poll-interval-ms=3600000"
})
class JdbcTimeMidnightTest {

	private static final ZoneId MOSCOW = ZoneId.of("Europe/Moscow");
	private static final OffsetDateTime MOSCOW_HALF_PAST_MIDNIGHT =
			OffsetDateTime.parse("2026-12-20T00:30:00+03:00");

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private CompletedOrderSource completedOrderSource;

	private Long orderId;

	@AfterEach
	void tearDown() {
		if (orderId != null) {
			jdbc.update("DELETE FROM analytics_outbox WHERE order_id = ?", orderId);
			jdbc.update("DELETE FROM customer_order WHERE id = ?", orderId);
			orderId = null;
		}
	}

	@Test
	void completedAtNearMoscowMidnightKeepsRestaurantDate() {
		KeyHolder keys = new GeneratedKeyHolder();
		jdbc.update(connection -> {
			PreparedStatement ps = connection.prepareStatement(
					"""
					INSERT INTO customer_order (status, total_amount, created_at, completed_at)
					VALUES ('COMPLETED', 740.00, ?, ?)
					""",
					new String[] { "id" });
			ps.setObject(1, MOSCOW_HALF_PAST_MIDNIGHT);
			ps.setObject(2, MOSCOW_HALF_PAST_MIDNIGHT);
			return ps;
		}, keys);
		Object generated = keys.getKeys() == null ? null : keys.getKeys().get("id");
		if (!(generated instanceof Number number)) {
			throw new IllegalStateException("Test order insert did not return id");
		}
		orderId = number.longValue();

		OffsetDateTime read = jdbc.query(
				"SELECT completed_at FROM customer_order WHERE id = ?",
				rs -> rs.next() ? readCompletedAt(rs) : null,
				orderId);
		assertEquals(MOSCOW_HALF_PAST_MIDNIGHT.toInstant(), read.toInstant());
		assertEquals(LocalDate.parse("2026-12-20"), read.atZoneSameInstant(MOSCOW).toLocalDate());
		assertEquals(LocalDate.parse("2026-12-19"), read.toInstant().atZone(java.time.ZoneOffset.UTC).toLocalDate());

		List<CompletedOrderFact> completed = completedOrderSource.findCompleted();
		CompletedOrderFact fact = completed.stream()
				.filter(item -> item.orderId() == orderId)
				.findFirst()
				.orElseThrow();
		assertEquals(MOSCOW_HALF_PAST_MIDNIGHT.toInstant(), fact.completedAt().toInstant());
		assertEquals(LocalDate.parse("2026-12-20"),
				fact.completedAt().atZoneSameInstant(MOSCOW).toLocalDate());
		assertEquals(new BigDecimal("740.00"), fact.totalAmount().setScale(2));
	}

	private static OffsetDateTime readCompletedAt(ResultSet rs) {
		try {
			return JdbcTime.read(rs, "completed_at");
		}
		catch (Exception ex) {
			throw new IllegalStateException(ex);
		}
	}

}
