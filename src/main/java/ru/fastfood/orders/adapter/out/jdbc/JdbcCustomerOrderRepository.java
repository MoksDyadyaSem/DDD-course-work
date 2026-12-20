package ru.fastfood.orders.adapter.out.jdbc;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import ru.fastfood.orders.domain.CustomerOrder;
import ru.fastfood.orders.domain.CustomerOrderItem;
import ru.fastfood.orders.domain.OrderStatus;
import ru.fastfood.orders.port.out.CustomerOrderRepository;

@Repository
public class JdbcCustomerOrderRepository implements CustomerOrderRepository {

	private final JdbcTemplate jdbc;

	public JdbcCustomerOrderRepository(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	@Override
	public CustomerOrder insert(CustomerOrder order) {
		KeyHolder keys = new GeneratedKeyHolder();
		jdbc.update(connection -> {
			PreparedStatement ps = connection.prepareStatement(
					"""
					INSERT INTO customer_order (
					    status, total_amount, created_at, placed_at, cooking_started_at,
					    ready_at, completed_at, cancelled_at
					) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
					""",
					new String[] { "id" });
			bindOrder(ps, order);
			return ps;
		}, keys);
		order.assignId(generatedId(keys, "Order"));
		saveItems(order);
		return findById(order.getId()).orElseThrow();
	}

	@Override
	public Optional<CustomerOrder> findById(long id) {
		List<CustomerOrder> rows = jdbc.query(
				"SELECT * FROM customer_order WHERE id = ?",
				(rs, rowNum) -> mapOrder(rs, loadItems(id)),
				id);
		return rows.stream().findFirst();
	}

	@Override
	public Optional<CustomerOrder> lockById(long id) {
		List<Long> locked = jdbc.query(
				"SELECT id FROM customer_order WHERE id = ? FOR UPDATE",
				(rs, rowNum) -> rs.getLong("id"),
				id);
		if (locked.isEmpty()) {
			return Optional.empty();
		}
		return findById(id);
	}

	@Override
	public void save(CustomerOrder order) {
		jdbc.update(
				"""
				UPDATE customer_order
				SET status = ?, total_amount = ?, created_at = ?, placed_at = ?, cooking_started_at = ?,
				    ready_at = ?, completed_at = ?, cancelled_at = ?
				WHERE id = ?
				""",
				order.getStatus().name(),
				order.getTotalAmount(),
				order.getCreatedAt(),
				order.getPlacedAt(),
				order.getCookingStartedAt(),
				order.getReadyAt(),
				order.getCompletedAt(),
				order.getCancelledAt(),
				order.getId());
		saveItems(order);
	}

	@Override
	public List<CustomerOrder> findAll(OrderStatus status) {
		if (status == null) {
			return loadOrders("SELECT id FROM customer_order ORDER BY id DESC");
		}
		return loadOrders("SELECT id FROM customer_order WHERE status = ? ORDER BY id DESC", status.name());
	}

	@Override
	public List<CustomerOrder> findKitchen() {
		return loadOrders(
				"SELECT id FROM customer_order WHERE status IN ('PLACED', 'COOKING') ORDER BY placed_at ASC, id ASC");
	}

	@Override
	public List<CustomerOrder> findReady() {
		return loadOrders("SELECT id FROM customer_order WHERE status = 'READY' ORDER BY ready_at ASC, id ASC");
	}

	@Override
	public List<CustomerOrder> findHistory() {
		return loadOrders(
				"SELECT id FROM customer_order WHERE status IN ('COMPLETED', 'CANCELLED') ORDER BY id DESC");
	}

	private List<CustomerOrder> loadOrders(String sql, Object... args) {
		List<Long> ids = jdbc.query(sql, (rs, rowNum) -> rs.getLong("id"), args);
		List<CustomerOrder> orders = new ArrayList<>();
		for (Long id : ids) {
			findById(id).ifPresent(orders::add);
		}
		return orders;
	}

	private CustomerOrder mapOrder(ResultSet rs, List<CustomerOrderItem> items) throws SQLException {
		return CustomerOrder.restore(
				rs.getLong("id"),
				OrderStatus.valueOf(rs.getString("status")),
				rs.getBigDecimal("total_amount"),
				JdbcTime.read(rs, "created_at"),
				JdbcTime.read(rs, "placed_at"),
				JdbcTime.read(rs, "cooking_started_at"),
				JdbcTime.read(rs, "ready_at"),
				JdbcTime.read(rs, "completed_at"),
				JdbcTime.read(rs, "cancelled_at"),
				items);
	}

	private List<CustomerOrderItem> loadItems(long orderId) {
		return jdbc.query(
				"""
				SELECT id, dish_id, dish_name, unit_price, quantity, prepared
				FROM customer_order_item
				WHERE customer_order_id = ?
				ORDER BY id ASC
				""",
				(rs, rowNum) -> new CustomerOrderItem(
						rs.getLong("id"),
						rs.getLong("dish_id"),
						rs.getString("dish_name"),
						rs.getBigDecimal("unit_price"),
						rs.getInt("quantity"),
						rs.getBoolean("prepared")),
				orderId);
	}

	private void saveItems(CustomerOrder order) {
		Set<Long> keep = new HashSet<>();
		for (CustomerOrderItem item : order.getItems()) {
			if (item.getId() == null) {
				insertItem(order.getId(), item);
			}
			else {
				jdbc.update(
						"""
						UPDATE customer_order_item
						SET dish_id = ?, dish_name = ?, unit_price = ?, quantity = ?, prepared = ?
						WHERE id = ? AND customer_order_id = ?
						""",
						item.getDishId(),
						item.getDishName(),
						item.getUnitPrice(),
						item.getQuantity(),
						item.isPrepared(),
						item.getId(),
						order.getId());
			}
			keep.add(item.getId());
		}
		List<Long> existing = jdbc.query(
				"SELECT id FROM customer_order_item WHERE customer_order_id = ?",
				(rs, rowNum) -> rs.getLong("id"),
				order.getId());
		for (Long itemId : existing) {
			if (!keep.contains(itemId)) {
				jdbc.update("DELETE FROM customer_order_item WHERE id = ?", itemId);
			}
		}
	}

	private void insertItem(long orderId, CustomerOrderItem item) {
		KeyHolder keys = new GeneratedKeyHolder();
		jdbc.update(connection -> {
			PreparedStatement ps = connection.prepareStatement(
					"""
					INSERT INTO customer_order_item (
					    customer_order_id, dish_id, dish_name, unit_price, quantity, prepared
					) VALUES (?, ?, ?, ?, ?, ?)
					""",
					new String[] { "id" });
			ps.setLong(1, orderId);
			ps.setLong(2, item.getDishId());
			ps.setString(3, item.getDishName());
			ps.setBigDecimal(4, item.getUnitPrice());
			ps.setInt(5, item.getQuantity());
			ps.setBoolean(6, item.isPrepared());
			return ps;
		}, keys);
		item.assignId(generatedId(keys, "Order item"));
	}

	private static long generatedId(KeyHolder keys, String entity) {
		Map<String, Object> generated = keys.getKeys();
		if (generated != null) {
			Object id = generated.get("id");
			if (id == null) {
				id = generated.get("ID");
			}
			if (id instanceof Number number) {
				return number.longValue();
			}
			if (generated.size() == 1) {
				Object only = generated.values().iterator().next();
				if (only instanceof Number number) {
					return number.longValue();
				}
			}
		}
		throw new IllegalStateException(entity + " insert did not return id");
	}

	private static void bindOrder(PreparedStatement ps, CustomerOrder order) throws SQLException {
		ps.setString(1, order.getStatus().name());
		ps.setBigDecimal(2, order.getTotalAmount());
		ps.setObject(3, order.getCreatedAt());
		ps.setObject(4, order.getPlacedAt());
		ps.setObject(5, order.getCookingStartedAt());
		ps.setObject(6, order.getReadyAt());
		ps.setObject(7, order.getCompletedAt());
		ps.setObject(8, order.getCancelledAt());
	}

}
