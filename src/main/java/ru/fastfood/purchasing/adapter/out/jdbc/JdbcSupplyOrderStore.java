package ru.fastfood.purchasing.adapter.out.jdbc;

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

import ru.fastfood.purchasing.domain.DeliveryStatus;
import ru.fastfood.purchasing.domain.SupplyOrderStatus;
import ru.fastfood.purchasing.port.out.SupplyOrderStorePort;

@Repository
public class JdbcSupplyOrderStore implements SupplyOrderStorePort {

	private static final RowMapper<OrderRecord> ORDER_MAPPER = (rs, rowNum) -> new OrderRecord(
			rs.getLong("id"),
			rs.getLong("supplier_id"),
			rs.getString("supplier_name"),
			SupplyOrderStatus.valueOf(rs.getString("status")),
			rs.getString("send_key"),
			PurchasingJdbcSupport.offsetDateTime(rs, "created_at"),
			PurchasingJdbcSupport.offsetDateTime(rs, "sent_at"),
			PurchasingJdbcSupport.offsetDateTime(rs, "responded_at"),
			rs.getString("response_comment"));

	private static final RowMapper<OrderLineRecord> LINE_MAPPER = (rs, rowNum) -> new OrderLineRecord(
			rs.getLong("id"),
			rs.getLong("product_id"),
			rs.getString("product_name"),
			rs.getString("unit"),
			rs.getBigDecimal("quantity"));

	private static final RowMapper<DeliveryRecord> DELIVERY_MAPPER = (rs, rowNum) -> new DeliveryRecord(
			rs.getLong("id"),
			rs.getLong("supply_order_id"),
			DeliveryStatus.valueOf(rs.getString("status")),
			PurchasingJdbcSupport.nullableBoolean(rs, "check_passed"),
			rs.getString("check_note"));

	private static final RowMapper<DeliveryLineRecord> DELIVERY_LINE_MAPPER = (rs, rowNum) -> new DeliveryLineRecord(
			rs.getLong("id"),
			rs.getLong("product_id"),
			rs.getString("product_name"),
			rs.getString("unit"),
			rs.getBigDecimal("quantity"),
			PurchasingJdbcSupport.localDate(rs, "expiry_date"));

	private final JdbcTemplate jdbc;

	public JdbcSupplyOrderStore(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	@Override
	public long insertDraft(long supplierId, String placeholderSendKey, OffsetDateTime createdAt) {
		KeyHolder keys = new GeneratedKeyHolder();
		jdbc.update(connection -> {
			PreparedStatement ps = connection.prepareStatement(
					"""
							INSERT INTO supply_order (supplier_id, status, send_key, created_at)
							VALUES (?, 'DRAFT', ?, ?)
							""",
					new String[] { "id" });
			ps.setLong(1, supplierId);
			ps.setString(2, placeholderSendKey);
			ps.setObject(3, createdAt);
			return ps;
		}, keys);
		return generatedId(keys);
	}

	@Override
	public void updateSendKey(long orderId, String sendKey) {
		jdbc.update("UPDATE supply_order SET send_key = ? WHERE id = ?", sendKey, orderId);
	}

	@Override
	public Optional<OrderRecord> lockById(long orderId) {
		List<Long> locked = jdbc.query(
				"SELECT id FROM supply_order WHERE id = ? FOR UPDATE",
				(rs, rowNum) -> rs.getLong("id"),
				orderId);
		if (locked.isEmpty()) {
			return Optional.empty();
		}
		return findById(orderId);
	}

	@Override
	public Optional<OrderRecord> findById(long orderId) {
		List<OrderRecord> rows = jdbc.query(
				"""
						SELECT o.id, o.supplier_id, s.name AS supplier_name, o.status, o.send_key,
						       o.created_at, o.sent_at, o.responded_at, o.response_comment
						FROM supply_order o
						JOIN supplier s ON s.id = o.supplier_id
						WHERE o.id = ?
						""",
				ORDER_MAPPER,
				orderId);
		return rows.stream().findFirst();
	}

	@Override
	public List<OrderRecord> findAll(SupplyOrderStatus statusFilter) {
		if (statusFilter == null) {
			return jdbc.query(
					"""
							SELECT o.id, o.supplier_id, s.name AS supplier_name, o.status, o.send_key,
							       o.created_at, o.sent_at, o.responded_at, o.response_comment
							FROM supply_order o
							JOIN supplier s ON s.id = o.supplier_id
							ORDER BY o.id DESC
							""",
					ORDER_MAPPER);
		}
		return jdbc.query(
				"""
						SELECT o.id, o.supplier_id, s.name AS supplier_name, o.status, o.send_key,
						       o.created_at, o.sent_at, o.responded_at, o.response_comment
						FROM supply_order o
						JOIN supplier s ON s.id = o.supplier_id
						WHERE o.status = ?
						ORDER BY o.id DESC
						""",
				ORDER_MAPPER,
				statusFilter.name());
	}

	@Override
	public void replaceLines(long orderId, List<LineDraft> lines) {
		jdbc.update("DELETE FROM supply_order_line WHERE supply_order_id = ?", orderId);
		for (LineDraft line : lines) {
			jdbc.update(
					"INSERT INTO supply_order_line (supply_order_id, product_id, quantity) VALUES (?, ?, ?)",
					orderId,
					line.productId(),
					line.quantity());
		}
	}

	@Override
	public List<OrderLineRecord> findLines(long orderId) {
		return jdbc.query(
				"""
						SELECT l.id, l.product_id, p.name AS product_name, p.unit, l.quantity
						FROM supply_order_line l
						JOIN product p ON p.id = l.product_id
						WHERE l.supply_order_id = ?
						ORDER BY l.id ASC
						""",
				LINE_MAPPER,
				orderId);
	}

	@Override
	public void markSent(long orderId, OffsetDateTime sentAt) {
		jdbc.update("UPDATE supply_order SET status = 'SENT', sent_at = ? WHERE id = ?", sentAt, orderId);
	}

	@Override
	public void markResponded(long orderId, SupplyOrderStatus status, String comment, OffsetDateTime respondedAt) {
		jdbc.update(
				"UPDATE supply_order SET status = ?, response_comment = ?, responded_at = ? WHERE id = ?",
				status.name(),
				comment,
				respondedAt,
				orderId);
	}

	@Override
	public long insertDelivery(long orderId, OffsetDateTime createdAt) {
		KeyHolder keys = new GeneratedKeyHolder();
		jdbc.update(connection -> {
			PreparedStatement ps = connection.prepareStatement(
					"INSERT INTO delivery (supply_order_id, status, created_at) VALUES (?, 'EXPECTED', ?)",
					new String[] { "id" });
			ps.setLong(1, orderId);
			ps.setObject(2, createdAt);
			return ps;
		}, keys);
		return generatedId(keys);
	}

	@Override
	public void insertDeliveryLine(long deliveryId, long orderLineId, long productId, BigDecimal quantity) {
		jdbc.update(
				"""
						INSERT INTO delivery_line (delivery_id, supply_order_line_id, product_id, quantity)
						VALUES (?, ?, ?, ?)
						""",
				deliveryId,
				orderLineId,
				productId,
				quantity);
	}

	@Override
	public Optional<DeliveryRecord> lockDeliveryByOrderId(long orderId) {
		List<DeliveryRecord> rows = jdbc.query(
				"""
						SELECT id, supply_order_id, status, check_passed, check_note
						FROM delivery WHERE supply_order_id = ?
						FOR UPDATE
						""",
				DELIVERY_MAPPER,
				orderId);
		return rows.stream().findFirst();
	}

	@Override
	public Optional<DeliveryRecord> findDeliveryByOrderId(long orderId) {
		List<DeliveryRecord> rows = jdbc.query(
				"""
						SELECT id, supply_order_id, status, check_passed, check_note
						FROM delivery WHERE supply_order_id = ?
						""",
				DELIVERY_MAPPER,
				orderId);
		return rows.stream().findFirst();
	}

	@Override
	public List<DeliveryLineRecord> findDeliveryLines(long deliveryId) {
		return jdbc.query(
				"""
						SELECT l.id, l.product_id, p.name AS product_name, p.unit, l.quantity, l.expiry_date
						FROM delivery_line l
						JOIN product p ON p.id = l.product_id
						WHERE l.delivery_id = ?
						ORDER BY l.id ASC
						""",
				DELIVERY_LINE_MAPPER,
				deliveryId);
	}

	@Override
	public void updateDeliveryStatus(long deliveryId, DeliveryStatus status) {
		jdbc.update("UPDATE delivery SET status = ? WHERE id = ?", status.name(), deliveryId);
	}

	@Override
	public void markDispatched(long deliveryId, OffsetDateTime at) {
		jdbc.update("UPDATE delivery SET status = 'DISPATCHED', dispatched_at = ? WHERE id = ?", at, deliveryId);
	}

	@Override
	public void markArrived(long deliveryId, OffsetDateTime at) {
		jdbc.update("UPDATE delivery SET status = 'ARRIVED', arrived_at = ? WHERE id = ?", at, deliveryId);
	}

	@Override
	public void markChecked(long deliveryId, boolean passed, String note, OffsetDateTime at) {
		jdbc.update(
				"UPDATE delivery SET status = 'CHECKED', check_passed = ?, check_note = ?, checked_at = ? WHERE id = ?",
				passed,
				note,
				at,
				deliveryId);
	}

	@Override
	public void updateDeliveryLineExpiry(long lineId, LocalDate expiryDate) {
		jdbc.update("UPDATE delivery_line SET expiry_date = ? WHERE id = ?", expiryDate, lineId);
	}

	@Override
	public void markAccepted(long deliveryId, OffsetDateTime at) {
		jdbc.update("UPDATE delivery SET status = 'ACCEPTED', accepted_at = ? WHERE id = ?", at, deliveryId);
	}

	@Override
	public void markRejected(long deliveryId, OffsetDateTime at) {
		jdbc.update("UPDATE delivery SET status = 'REJECTED', rejected_at = ? WHERE id = ?", at, deliveryId);
	}

	@Override
	public void markReturnRequested(long deliveryId, OffsetDateTime at) {
		jdbc.update(
				"UPDATE delivery SET status = 'RETURN_REQUESTED', return_requested_at = ? WHERE id = ?",
				at,
				deliveryId);
	}

	@Override
	public void markReturned(long deliveryId, OffsetDateTime at) {
		jdbc.update("UPDATE delivery SET status = 'RETURNED', returned_at = ? WHERE id = ?", at, deliveryId);
	}

	@Override
	public void markCancelled(long deliveryId, OffsetDateTime at) {
		jdbc.update("UPDATE delivery SET status = 'CANCELLED', cancelled_at = ? WHERE id = ?", at, deliveryId);
	}

	private static long generatedId(KeyHolder keys) {
		Number id = keys.getKey();
		if (id == null && keys.getKeys() != null) {
			Object value = keys.getKeys().get("id");
			if (value == null) {
				value = keys.getKeys().get("ID");
			}
			if (value instanceof Number number) {
				id = number;
			}
		}
		if (id == null) {
			throw new IllegalStateException("Generated key is missing");
		}
		return id.longValue();
	}
}
