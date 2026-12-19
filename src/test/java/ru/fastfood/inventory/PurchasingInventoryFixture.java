package ru.fastfood.inventory;

import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;

import ru.fastfood.shared.port.RestaurantClock;

public final class PurchasingInventoryFixture {

	private final JdbcTemplate jdbc;
	private final RestaurantClock clock;
	private final List<Long> productIds = new ArrayList<>();
	private final List<Long> supplierIds = new ArrayList<>();

	public PurchasingInventoryFixture(JdbcTemplate jdbc, RestaurantClock clock) {
		this.jdbc = jdbc;
		this.clock = clock;
	}

	public void cleanupCreatedRows() {
		List<Long> orderIds = findOwnedOrderIds();
		List<Long> deliveryIds = findDeliveryIds(orderIds);

		for (Long productId : productIds) {
			jdbc.update(
					"DELETE FROM inventory_count_line WHERE inventory_count_id IN (SELECT id FROM inventory_count WHERE product_id = ?)",
					productId);
			jdbc.update("DELETE FROM inventory_count WHERE product_id = ?", productId);
			jdbc.update(
					"DELETE FROM stock_receipt WHERE stock_batch_id IN (SELECT id FROM stock_batch WHERE product_id = ?)",
					productId);
		}
		for (Long deliveryId : deliveryIds) {
			jdbc.update("DELETE FROM stock_receipt WHERE delivery_id = ?", deliveryId);
			jdbc.update("DELETE FROM delivery_line WHERE delivery_id = ?", deliveryId);
			jdbc.update("DELETE FROM delivery WHERE id = ?", deliveryId);
		}
		for (Long orderId : orderIds) {
			jdbc.update("DELETE FROM supply_order_line WHERE supply_order_id = ?", orderId);
			jdbc.update("DELETE FROM supply_order WHERE id = ?", orderId);
		}
		for (Long productId : productIds) {
			jdbc.update("DELETE FROM stock_batch WHERE product_id = ?", productId);
			jdbc.update("DELETE FROM critical_stock_notice WHERE product_id = ?", productId);
			jdbc.update("DELETE FROM stock_item WHERE product_id = ?", productId);
			jdbc.update("DELETE FROM product WHERE id = ?", productId);
		}
		for (Long supplierId : supplierIds) {
			jdbc.update("DELETE FROM supplier WHERE id = ?", supplierId);
		}
		productIds.clear();
		supplierIds.clear();
	}

	private List<Long> findOwnedOrderIds() {
		Set<Long> orderIds = new LinkedHashSet<>();
		for (Long supplierId : supplierIds) {
			orderIds.addAll(jdbc.query(
					"SELECT id FROM supply_order WHERE supplier_id = ?",
					(rs, rowNum) -> rs.getLong(1),
					supplierId));
		}
		return new ArrayList<>(orderIds);
	}

	private List<Long> findDeliveryIds(List<Long> orderIds) {
		List<Long> deliveryIds = new ArrayList<>();
		for (Long orderId : orderIds) {
			deliveryIds.addAll(jdbc.query(
					"SELECT id FROM delivery WHERE supply_order_id = ?",
					(rs, rowNum) -> rs.getLong(1),
					orderId));
		}
		return deliveryIds;
	}

	public long insertSupplier(String name, boolean active) {
		long id = insert("INSERT INTO supplier (name, active) VALUES (?, ?)", name + "-" + UUID.randomUUID(), active);
		supplierIds.add(id);
		return id;
	}

	public long insertProduct(String sku, String name, String unit, String threshold) {
		long productId = insertProductWithoutStockItem(sku, name, unit, threshold);
		jdbc.update("INSERT INTO stock_item (product_id, version) VALUES (?, 1)", productId);
		return productId;
	}

	public long insertProductWithoutStockItem(String sku, String name, String unit, String threshold) {
		long productId = insert(
				"INSERT INTO product (sku, name, unit, critical_threshold) VALUES (?, ?, ?, ?)",
				sku + "-" + UUID.randomUUID().toString().substring(0, 8),
				name,
				unit,
				new BigDecimal(threshold));
		productIds.add(productId);
		return productId;
	}

	public long insertBatch(long productId, String quantity, LocalDate expiryDate) {
		Long stockItemId = jdbc.queryForObject("SELECT id FROM stock_item WHERE product_id = ?", Long.class, productId);
		OffsetDateTime receivedAt = clock.now();
		return insert(
				"""
						INSERT INTO stock_batch
						    (stock_item_id, product_id, quantity, expiry_date, received_at, source_delivery_line_id, written_off)
						VALUES (?, ?, ?, ?, ?, NULL, FALSE)
						""",
				stockItemId,
				productId,
				new BigDecimal(quantity),
				expiryDate,
				receivedAt);
	}

	public BigDecimal batchQuantity(long batchId) {
		return jdbc.queryForObject("SELECT quantity FROM stock_batch WHERE id = ?", BigDecimal.class, batchId);
	}

	public BigDecimal batchQuantityAfterReceipts(long productId) {
		BigDecimal total = jdbc.queryForObject(
				"SELECT COALESCE(SUM(quantity), 0) FROM stock_batch WHERE product_id = ? AND written_off = FALSE",
				BigDecimal.class,
				productId);
		return total == null ? BigDecimal.ZERO : total;
	}

	public int batchCountForProduct(long productId) {
		Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM stock_batch WHERE product_id = ?", Integer.class,
				productId);
		return count == null ? 0 : count;
	}

	public int supplyOrdersForProduct(long productId) {
		Integer count = jdbc.queryForObject(
				"SELECT COUNT(*) FROM supply_order_line WHERE product_id = ?",
				Integer.class,
				productId);
		return count == null ? 0 : count;
	}

	public LocalDate today() {
		return clock.restaurantDate();
	}

	public long stockVersion(long productId) {
		Long version = jdbc.queryForObject("SELECT version FROM stock_item WHERE product_id = ?", Long.class, productId);
		return version == null ? 0L : version;
	}

	public boolean batchWrittenOff(long batchId) {
		Boolean writtenOff = jdbc.queryForObject("SELECT written_off FROM stock_batch WHERE id = ?", Boolean.class,
				batchId);
		return Boolean.TRUE.equals(writtenOff);
	}

	public boolean stockItemExists(long productId) {
		Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM stock_item WHERE product_id = ?", Integer.class,
				productId);
		return count != null && count > 0;
	}

	public String deliveryStatus(long supplyOrderId) {
		return jdbc.queryForObject("SELECT status FROM delivery WHERE supply_order_id = ?", String.class, supplyOrderId);
	}

	public long deliveryId(long supplyOrderId) {
		Long id = jdbc.queryForObject("SELECT id FROM delivery WHERE supply_order_id = ?", Long.class, supplyOrderId);
		return id == null ? 0L : id;
	}

	public int receiptCountForDelivery(long deliveryId) {
		Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM stock_receipt WHERE delivery_id = ?", Integer.class,
				deliveryId);
		return count == null ? 0 : count;
	}

	public int receiptCountForProduct(long productId) {
		Integer count = jdbc.queryForObject(
				"""
						SELECT COUNT(*) FROM stock_receipt r
						JOIN stock_batch b ON b.id = r.stock_batch_id
						WHERE b.product_id = ?
						""",
				Integer.class,
				productId);
		return count == null ? 0 : count;
	}

	private long insert(String sql, Object... args) {
		KeyHolder keys = new GeneratedKeyHolder();
		jdbc.update(connection -> {
			PreparedStatement ps = connection.prepareStatement(sql, new String[] { "id" });
			for (int i = 0; i < args.length; i++) {
				ps.setObject(i + 1, args[i]);
			}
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

}
