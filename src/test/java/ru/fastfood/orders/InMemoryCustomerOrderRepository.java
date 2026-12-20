package ru.fastfood.orders;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import ru.fastfood.orders.domain.CustomerOrder;
import ru.fastfood.orders.domain.CustomerOrderItem;
import ru.fastfood.orders.domain.OrderStatus;
import ru.fastfood.orders.port.out.CustomerOrderRepository;

public final class InMemoryCustomerOrderRepository implements CustomerOrderRepository {

	private final Map<Long, CustomerOrder> orders = new LinkedHashMap<>();
	private long nextOrderId = 1;
	private long nextItemId = 1;

	@Override
	public CustomerOrder insert(CustomerOrder order) {
		order.assignId(nextOrderId++);
		assignItemIds(order);
		orders.put(order.getId(), copy(order));
		return copy(order);
	}

	@Override
	public Optional<CustomerOrder> findById(long id) {
		CustomerOrder order = orders.get(id);
		return order == null ? Optional.empty() : Optional.of(copy(order));
	}

	@Override
	public Optional<CustomerOrder> lockById(long id) {
		return findById(id);
	}

	@Override
	public void save(CustomerOrder order) {
		assignItemIds(order);
		orders.put(order.getId(), copy(order));
	}

	@Override
	public List<CustomerOrder> findAll(OrderStatus status) {
		return orders.values().stream()
				.filter(order -> status == null || order.getStatus() == status)
				.sorted(Comparator.comparing(CustomerOrder::getId).reversed())
				.map(this::copy)
				.toList();
	}

	@Override
	public List<CustomerOrder> findKitchen() {
		return orders.values().stream()
				.filter(order -> order.getStatus() == OrderStatus.PLACED || order.getStatus() == OrderStatus.COOKING)
				.sorted(Comparator.comparing(CustomerOrder::getPlacedAt).thenComparing(CustomerOrder::getId))
				.map(this::copy)
				.toList();
	}

	@Override
	public List<CustomerOrder> findReady() {
		return orders.values().stream()
				.filter(order -> order.getStatus() == OrderStatus.READY)
				.sorted(Comparator.comparing(CustomerOrder::getReadyAt).thenComparing(CustomerOrder::getId))
				.map(this::copy)
				.toList();
	}

	@Override
	public List<CustomerOrder> findHistory() {
		return orders.values().stream()
				.filter(order -> order.getStatus() == OrderStatus.COMPLETED || order.getStatus() == OrderStatus.CANCELLED)
				.sorted(Comparator.comparing(CustomerOrder::getId).reversed())
				.map(this::copy)
				.toList();
	}

	private void assignItemIds(CustomerOrder order) {
		for (CustomerOrderItem item : order.getItems()) {
			if (item.getId() == null) {
				item.assignId(nextItemId++);
			}
		}
	}

	private CustomerOrder copy(CustomerOrder order) {
		List<CustomerOrderItem> items = new ArrayList<>();
		for (CustomerOrderItem item : order.getItems()) {
			items.add(new CustomerOrderItem(
					item.getId(),
					item.getDishId(),
					item.getDishName(),
					item.getUnitPrice(),
					item.getQuantity(),
					item.isPrepared()));
		}
		return CustomerOrder.restore(
				order.getId(),
				order.getStatus(),
				order.getTotalAmount(),
				order.getCreatedAt(),
				order.getPlacedAt(),
				order.getCookingStartedAt(),
				order.getReadyAt(),
				order.getCompletedAt(),
				order.getCancelledAt(),
				items);
	}

}
