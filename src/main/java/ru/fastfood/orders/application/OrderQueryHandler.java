package ru.fastfood.orders.application;

import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import ru.fastfood.orders.domain.CustomerOrder;
import ru.fastfood.orders.domain.OrderStatus;
import ru.fastfood.orders.port.in.MenuDishView;
import ru.fastfood.orders.port.in.MenuQueryPort;
import ru.fastfood.orders.port.in.OrderQueryPort;
import ru.fastfood.orders.port.in.OrderView;
import ru.fastfood.orders.port.out.CustomerOrderRepository;
import ru.fastfood.orders.port.out.MenuDishRepository;
import ru.fastfood.shared.port.RestaurantClock;

@Service
public class OrderQueryHandler implements OrderQueryPort, MenuQueryPort {

	private final CustomerOrderRepository orders;
	private final MenuDishRepository menu;
	private final RestaurantClock clock;

	public OrderQueryHandler(CustomerOrderRepository orders, MenuDishRepository menu, RestaurantClock clock) {
		this.orders = orders;
		this.menu = menu;
		this.clock = clock;
	}

	@Override
	@Transactional(readOnly = true)
	public List<MenuDishView> menu() {
		return menu.findActive().stream().map(OrderViews::dish).toList();
	}

	@Override
	@Transactional(readOnly = true)
	public List<OrderView> list(String status) {
		OrderStatus filter = parseStatus(status);
		return OrderViews.orders(orders.findAll(filter), clock.zone());
	}

	@Override
	@Transactional(readOnly = true)
	public List<OrderView> kitchen() {
		return OrderViews.orders(orders.findKitchen(), clock.zone());
	}

	@Override
	@Transactional(readOnly = true)
	public List<OrderView> ready() {
		return OrderViews.orders(orders.findReady(), clock.zone());
	}

	@Override
	@Transactional(readOnly = true)
	public List<OrderView> history() {
		return OrderViews.orders(orders.findHistory(), clock.zone());
	}

	@Override
	@Transactional(readOnly = true)
	public OrderView get(long id) {
		CustomerOrder order = orders.findById(id).orElseThrow(() -> OrderErrors.notFound("Заказ не найден"));
		return OrderViews.order(order, clock.zone());
	}

	private static OrderStatus parseStatus(String status) {
		if (status == null || status.isBlank()) {
			return null;
		}
		try {
			return OrderStatus.valueOf(status);
		}
		catch (IllegalArgumentException ex) {
			throw OrderErrors.validation("Неизвестный статус заказа");
		}
	}

}
