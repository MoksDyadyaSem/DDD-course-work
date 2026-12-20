package ru.fastfood.inventory.adapter.out.jdbc;

import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import ru.fastfood.inventory.port.out.CriticalNoticeStorePort;

@Repository
public class JdbcCriticalNoticeStore implements CriticalNoticeStorePort {

	private static final RowMapper<NoticeRecord> MAPPER = (rs, rowNum) -> new NoticeRecord(
			rs.getLong("id"),
			rs.getLong("product_id"),
			rs.getBigDecimal("usable_quantity"),
			rs.getBigDecimal("threshold"),
			JdbcSupport.offsetDateTime(rs, "raised_at"),
			rs.getBoolean("acknowledged"));

	private final JdbcTemplate jdbc;

	public JdbcCriticalNoticeStore(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	@Override
	public long insert(long productId, BigDecimal usableQuantity, BigDecimal threshold, OffsetDateTime raisedAt) {
		KeyHolder keys = new GeneratedKeyHolder();
		jdbc.update(connection -> {
			PreparedStatement ps = connection.prepareStatement(
					"""
							INSERT INTO critical_stock_notice
							    (product_id, usable_quantity, threshold, raised_at, acknowledged)
							VALUES (?, ?, ?, ?, FALSE)
							""",
					new String[] { "id" });
			ps.setLong(1, productId);
			ps.setBigDecimal(2, usableQuantity);
			ps.setBigDecimal(3, threshold);
			ps.setObject(4, raisedAt);
			return ps;
		}, keys);
		Number id = keys.getKey();
		if (id == null && keys.getKeys() != null && keys.getKeys().get("id") instanceof Number number) {
			id = number;
		}
		if (id == null) {
			throw new IllegalStateException("Generated key is missing");
		}
		return id.longValue();
	}

	@Override
	public Optional<NoticeRecord> findById(long noticeId) {
		List<NoticeRecord> rows = jdbc.query(
				"""
						SELECT id, product_id, usable_quantity, threshold, raised_at, acknowledged
						FROM critical_stock_notice WHERE id = ?
						""",
				MAPPER,
				noticeId);
		return rows.stream().findFirst();
	}

	@Override
	public List<NoticeRecord> findOpen() {
		return jdbc.query(
				"""
						SELECT id, product_id, usable_quantity, threshold, raised_at, acknowledged
						FROM critical_stock_notice
						WHERE acknowledged = FALSE
						ORDER BY raised_at ASC, id ASC
						""",
				MAPPER);
	}

	@Override
	public Optional<NoticeRecord> findLatestOpen(long productId) {
		List<NoticeRecord> rows = jdbc.query(
				"""
						SELECT id, product_id, usable_quantity, threshold, raised_at, acknowledged
						FROM critical_stock_notice
						WHERE product_id = ? AND acknowledged = FALSE
						ORDER BY raised_at DESC, id DESC
						""",
				MAPPER,
				productId);
		return rows.stream().findFirst();
	}

	@Override
	public void acknowledge(long noticeId) {
		jdbc.update("UPDATE critical_stock_notice SET acknowledged = TRUE WHERE id = ?", noticeId);
	}
}
