package ru.fastfood.inventory.adapter.out.jdbc;

import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import ru.fastfood.inventory.port.out.StockStorePort;

@Repository
public class JdbcStockStore implements StockStorePort {

	private static final RowMapper<StockItemRecord> ITEM_MAPPER = (rs, rowNum) -> new StockItemRecord(
			rs.getLong("id"),
			rs.getLong("product_id"),
			rs.getLong("version"));

	private static final RowMapper<BatchRecord> BATCH_MAPPER = (rs, rowNum) -> new BatchRecord(
			rs.getLong("id"),
			rs.getLong("stock_item_id"),
			rs.getLong("product_id"),
			rs.getBigDecimal("quantity"),
			JdbcSupport.localDate(rs, "expiry_date"),
			JdbcSupport.offsetDateTime(rs, "received_at"),
			JdbcSupport.nullableLong(rs, "source_delivery_line_id"),
			rs.getBoolean("written_off"));

	private final JdbcTemplate jdbc;

	public JdbcStockStore(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	@Override
	public Optional<StockItemRecord> lockByProductId(long productId) {
		List<StockItemRecord> rows = jdbc.query(
				"SELECT id, product_id, version FROM stock_item WHERE product_id = ? FOR UPDATE",
				ITEM_MAPPER,
				productId);
		return rows.stream().findFirst();
	}

	@Override
	public StockItemRecord lockOrCreate(long productId) {
		List<Long> lockedProducts = jdbc.query(
				"SELECT id FROM product WHERE id = ? FOR UPDATE",
				(rs, rowNum) -> rs.getLong("id"),
				productId);
		if (lockedProducts.isEmpty()) {
			throw new IllegalStateException("Product " + productId + " is missing");
		}
		Optional<StockItemRecord> existing = lockByProductId(productId);
		if (existing.isPresent()) {
			return existing.get();
		}
		jdbc.update("INSERT INTO stock_item (product_id, version) VALUES (?, 0)", productId);
		return lockByProductId(productId).orElseThrow();
	}

	@Override
	public Optional<StockItemRecord> findByProductId(long productId) {
		List<StockItemRecord> rows = jdbc.query(
				"SELECT id, product_id, version FROM stock_item WHERE product_id = ?",
				ITEM_MAPPER,
				productId);
		return rows.stream().findFirst();
	}

	@Override
	public List<StockItemRecord> findAllItems() {
		return jdbc.query("SELECT id, product_id, version FROM stock_item ORDER BY product_id ASC", ITEM_MAPPER);
	}

	@Override
	public List<BatchRecord> findBatches(long productId) {
		return jdbc.query(
				"""
						SELECT id, stock_item_id, product_id, quantity, expiry_date, received_at,
						       source_delivery_line_id, written_off
						FROM stock_batch
						WHERE product_id = ?
						ORDER BY expiry_date ASC, id ASC
						""",
				BATCH_MAPPER,
				productId);
	}

	@Override
	public List<BatchRecord> findOpenBatches(long productId) {
		return jdbc.query(
				"""
						SELECT id, stock_item_id, product_id, quantity, expiry_date, received_at,
						       source_delivery_line_id, written_off
						FROM stock_batch
						WHERE product_id = ? AND written_off = FALSE
						ORDER BY expiry_date ASC, id ASC
						""",
				BATCH_MAPPER,
				productId);
	}

	@Override
	public List<BatchRecord> findExpiredOpenBatches(LocalDate restaurantDate) {
		return jdbc.query(
				"""
						SELECT id, stock_item_id, product_id, quantity, expiry_date, received_at,
						       source_delivery_line_id, written_off
						FROM stock_batch
						WHERE written_off = FALSE AND quantity > 0 AND expiry_date < ?
						ORDER BY product_id ASC, expiry_date ASC, id ASC
						""",
				BATCH_MAPPER,
				restaurantDate);
	}

	@Override
	public List<BatchRecord> findExpiredOpenBatches(long productId, LocalDate restaurantDate) {
		return jdbc.query(
				"""
						SELECT id, stock_item_id, product_id, quantity, expiry_date, received_at,
						       source_delivery_line_id, written_off
						FROM stock_batch
						WHERE product_id = ? AND written_off = FALSE AND quantity > 0 AND expiry_date < ?
						ORDER BY expiry_date ASC, id ASC
						""",
				BATCH_MAPPER,
				productId,
				restaurantDate);
	}

	@Override
	public void updateBatchQuantity(long batchId, BigDecimal quantity) {
		jdbc.update("UPDATE stock_batch SET quantity = ? WHERE id = ?", quantity, batchId);
	}

	@Override
	public boolean markWrittenOffIfOpen(long batchId) {
		int updated = jdbc.update(
				"UPDATE stock_batch SET written_off = TRUE WHERE id = ? AND written_off = FALSE",
				batchId);
		return updated > 0;
	}

	@Override
	public void incrementVersion(long stockItemId) {
		jdbc.update("UPDATE stock_item SET version = version + 1 WHERE id = ?", stockItemId);
	}

	@Override
	public long insertBatch(long stockItemId, long productId, BigDecimal quantity, LocalDate expiryDate,
			OffsetDateTime receivedAt, Long sourceDeliveryLineId) {
		KeyHolder keys = new GeneratedKeyHolder();
		jdbc.update(connection -> {
			PreparedStatement ps = connection.prepareStatement(
					"""
							INSERT INTO stock_batch
							    (stock_item_id, product_id, quantity, expiry_date, received_at, source_delivery_line_id, written_off)
							VALUES (?, ?, ?, ?, ?, ?, FALSE)
							""",
					new String[] { "id" });
			ps.setLong(1, stockItemId);
			ps.setLong(2, productId);
			ps.setBigDecimal(3, quantity);
			ps.setObject(4, expiryDate);
			ps.setObject(5, receivedAt);
			if (sourceDeliveryLineId == null) {
				ps.setObject(6, null);
			}
			else {
				ps.setLong(6, sourceDeliveryLineId);
			}
			return ps;
		}, keys);
		return generatedId(keys);
	}

	@Override
	public boolean receiptExists(long deliveryLineId) {
		Integer count = jdbc.queryForObject(
				"SELECT COUNT(*) FROM stock_receipt WHERE delivery_line_id = ?",
				Integer.class,
				deliveryLineId);
		return count != null && count > 0;
	}

	@Override
	public void insertReceipt(long deliveryId, long deliveryLineId, long stockBatchId, BigDecimal quantity,
			OffsetDateTime receivedAt) {
		jdbc.update(
				"""
						INSERT INTO stock_receipt (delivery_id, delivery_line_id, stock_batch_id, quantity, received_at)
						VALUES (?, ?, ?, ?, ?)
						""",
				deliveryId,
				deliveryLineId,
				stockBatchId,
				quantity,
				receivedAt);
	}

	private static long generatedId(KeyHolder keys) {
		Number id = keys.getKey();
		if (id == null && keys.getKeys() != null && keys.getKeys().get("id") instanceof Number number) {
			id = number;
		}
		if (id == null) {
			throw new IllegalStateException("Generated key is missing");
		}
		return id.longValue();
	}
}
