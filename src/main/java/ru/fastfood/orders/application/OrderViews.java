package ru.fastfood.orders.application;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

import ru.fastfood.orders.domain.CustomerOrder;
import ru.fastfood.orders.domain.CustomerOrderItem;
import ru.fastfood.orders.domain.MenuDish;
import ru.fastfood.orders.port.in.MenuDishView;
import ru.fastfood.orders.port.in.OrderItemView;
import ru.fastfood.orders.port.in.OrderView;

final class OrderViews {

	private OrderViews() {
	}

	static OrderView order(CustomerOrder order, ZoneId zone) {
		List<OrderItemView> items = new ArrayList<>();
		for (CustomerOrderItem item : order.getItems()) {
			items.add(new OrderItemView(
					item.getId(),
					item.getDishId(),
					item.getDishName(),
					item.getUnitPrice(),
					item.getQuantity(),
					item.lineAmount(),
					item.isPrepared()));
		}
		return new OrderView(
				order.getId(),
				order.getStatus().name(),
				order.getTotalAmount(),
				inZone(order.getCreatedAt(), zone),
				inZone(order.getPlacedAt(), zone),
				inZone(order.getCookingStartedAt(), zone),
				inZone(order.getReadyAt(), zone),
				inZone(order.getCompletedAt(), zone),
				inZone(order.getCancelledAt(), zone),
				List.copyOf(items));
	}

	static MenuDishView dish(MenuDish dish) {
		return new MenuDishView(dish.id(), dish.name(), dish.price(), dish.active());
	}

	static List<OrderView> orders(List<CustomerOrder> orders, ZoneId zone) {
		List<OrderView> views = new ArrayList<>();
		for (CustomerOrder order : orders) {
			views.add(order(order, zone));
		}
		return List.copyOf(views);
	}

	private static OffsetDateTime inZone(OffsetDateTime value, ZoneId zone) {
		return value == null ? null : value.atZoneSameInstant(zone).toOffsetDateTime();
	}

}
