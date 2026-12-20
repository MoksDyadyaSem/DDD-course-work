package ru.fastfood.orders.adapter.out.jdbc;

import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import ru.fastfood.shared.port.CompletedOrderSource;

@Repository
public class JdbcCompletedOrderSource implements CompletedOrderSource {

	private final JdbcTemplate jdbc;

	public JdbcCompletedOrderSource(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	@Override
	public List<CompletedOrderFact> findCompleted() {
		return jdbc.query(
				"""
				SELECT id, completed_at, total_amount
				FROM customer_order
				WHERE status = 'COMPLETED'
				ORDER BY id ASC
				""",
				(rs, rowNum) -> new CompletedOrderFact(
						rs.getLong("id"),
						JdbcTime.read(rs, "completed_at"),
						rs.getBigDecimal("total_amount")));
	}

	@Override
	public long maxCompletedOrderId() {
		Long max = jdbc.queryForObject("SELECT MAX(id) FROM customer_order WHERE status = 'COMPLETED'", Long.class);
		return max == null ? 0 : max;
	}

	@Override
	public List<CompletedOrderFact> findCompletedAfter(long cursor, long upperBound, int limit) {
		return jdbc.query(
				"""
				SELECT id, completed_at, total_amount
				FROM customer_order
				WHERE status = 'COMPLETED' AND id > ? AND id <= ?
				ORDER BY id ASC
				LIMIT ?
				""",
				(rs, rowNum) -> new CompletedOrderFact(
						rs.getLong("id"),
						JdbcTime.read(rs, "completed_at"),
						rs.getBigDecimal("total_amount")),
				cursor, upperBound, limit);
	}

}
