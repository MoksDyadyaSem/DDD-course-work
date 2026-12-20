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

import ru.fastfood.inventory.port.out.InventoryCountStorePort;

@Repository
public class JdbcInventoryCountStore implements InventoryCountStorePort {

	private static final RowMapper<CountRecord> COUNT_MAPPER = (rs, rowNum) -> new CountRecord(
			rs.getLong("id"),
			rs.getLong("stock_item_id"),
			rs.getLong("product_id"),
			rs.getLong("stock_version"),
			JdbcSupport.offsetDateTime(rs, "counted_at"),
			rs.getBoolean("adjusted"));

	private static final RowMapper<CountLineRecord> LINE_MAPPER = (rs, rowNum) -> new CountLineRecord(
			rs.getLong("stock_batch_id"),
			rs.getBigDecimal("counted_quantity"));

	private final JdbcTemplate jdbc;

	public JdbcInventoryCountStore(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	@Override
	public long insertCount(long stockItemId, long productId, long stockVersion, OffsetDateTime countedAt) {
		KeyHolder keys = new GeneratedKeyHolder();
		jdbc.update(connection -> {
			PreparedStatement ps = connection.prepareStatement(
					"""
							INSERT INTO inventory_count (stock_item_id, product_id, stock_version, counted_at, adjusted)
							VALUES (?, ?, ?, ?, FALSE)
							""",
					new String[] { "id" });
			ps.setLong(1, stockItemId);
			ps.setLong(2, productId);
			ps.setLong(3, stockVersion);
			ps.setObject(4, countedAt);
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
	public void insertLine(long countId, long batchId, BigDecimal countedQuantity) {
		jdbc.update(
				"INSERT INTO inventory_count_line (inventory_count_id, stock_batch_id, counted_quantity) VALUES (?, ?, ?)",
				countId,
				batchId,
				countedQuantity);
	}

	@Override
	public Optional<CountRecord> findById(long countId) {
		List<CountRecord> rows = jdbc.query(
				"""
						SELECT id, stock_item_id, product_id, stock_version, counted_at, adjusted
						FROM inventory_count WHERE id = ?
						""",
				COUNT_MAPPER,
				countId);
		return rows.stream().findFirst();
	}

	@Override
	public List<CountLineRecord> findLines(long countId) {
		return jdbc.query(
				"""
						SELECT stock_batch_id, counted_quantity
						FROM inventory_count_line
						WHERE inventory_count_id = ?
						ORDER BY stock_batch_id ASC
						""",
				LINE_MAPPER,
				countId);
	}

	@Override
	public void markAdjusted(long countId) {
		jdbc.update("UPDATE inventory_count SET adjusted = TRUE WHERE id = ?", countId);
	}
}
