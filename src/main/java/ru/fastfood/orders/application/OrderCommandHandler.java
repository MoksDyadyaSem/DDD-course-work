package ru.fastfood.orders.application;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import ru.fastfood.orders.domain.CustomerOrder;
import ru.fastfood.orders.domain.MenuDish;
import ru.fastfood.orders.domain.OrderDomainException;
import ru.fastfood.orders.port.in.OrderCommandPort;
import ru.fastfood.orders.port.in.OrderView;
import ru.fastfood.orders.port.out.CustomerOrderRepository;
import ru.fastfood.orders.port.out.MenuDishRepository;
import ru.fastfood.shared.port.CompletedOrderSink;
import ru.fastfood.shared.port.RestaurantClock;

@Service
public class OrderCommandHandler implements OrderCommandPort {

	private final CustomerOrderRepository orders;
	private final MenuDishRepository menu;
	private final RestaurantClock clock;
	private final CompletedOrderSink completedOrderSink;

	public OrderCommandHandler(CustomerOrderRepository orders, MenuDishRepository menu, RestaurantClock clock,
			CompletedOrderSink completedOrderSink) {
		this.orders = orders;
		this.menu = menu;
		this.clock = clock;
		this.completedOrderSink = completedOrderSink;
	}

	@Override
	@Transactional
	public OrderView createDraft() {
		CustomerOrder order = orders.insert(CustomerOrder.draft(clock.now()));
		return OrderViews.order(order, clock.zone());
	}

	@Override
	@Transactional
	public OrderView addItem(long orderId, long dishId, int quantity) {
		CustomerOrder order = lock(orderId);
		MenuDish dish = menu.findById(dishId).filter(MenuDish::active).orElseThrow(OrderErrors::dishNotFound);
		apply(() -> order.addItem(dish, quantity));
		orders.save(order);
		return view(orderId);
	}

	@Override
	@Transactional
	public OrderView changeItem(long orderId, long itemId, int quantity) {
		CustomerOrder order = lock(orderId);
		apply(() -> order.changeItem(itemId, quantity));
		orders.save(order);
		return view(orderId);
	}

	@Override
	@Transactional
	public OrderView removeItem(long orderId, long itemId) {
		CustomerOrder order = lock(orderId);
		apply(() -> order.removeItem(itemId));
		orders.save(order);
		return view(orderId);
	}

	@Override
	@Transactional
	public OrderView place(long orderId) {
		CustomerOrder order = lock(orderId);
		apply(() -> order.place(clock.now()));
		orders.save(order);
		return view(orderId);
	}

	@Override
	@Transactional
	public OrderView start(long orderId) {
		CustomerOrder order = lock(orderId);
		apply(() -> order.start(clock.now()));
		orders.save(order);
		return view(orderId);
	}

	@Override
	@Transactional
	public OrderView prepareItem(long orderId, long itemId) {
		CustomerOrder order = lock(orderId);
		apply(() -> order.prepareItem(itemId, clock.now()));
		orders.save(order);
		return view(orderId);
	}

	@Override
	@Transactional
	public OrderView complete(long orderId) {
		CustomerOrder order = lock(orderId);
		boolean changed = apply(() -> order.complete(clock.now()));
		if (changed) {
			orders.save(order);
			completedOrderSink.publish(order.getId(), order.getCompletedAt(), order.getTotalAmount());
		}
		return view(orderId);
	}

	@Override
	@Transactional
	public OrderView cancel(long orderId) {
		CustomerOrder order = lock(orderId);
		apply(() -> order.cancel(clock.now()));
		orders.save(order);
		return view(orderId);
	}

	private CustomerOrder lock(long orderId) {
		return orders.lockById(orderId).orElseThrow(() -> OrderErrors.notFound("Заказ не найден"));
	}

	private OrderView view(long orderId) {
		CustomerOrder order = orders.findById(orderId).orElseThrow(() -> OrderErrors.notFound("Заказ не найден"));
		return OrderViews.order(order, clock.zone());
	}

	private static boolean apply(Transition transition) {
		try {
			return transition.run();
		}
		catch (OrderDomainException ex) {
			throw OrderErrors.fromDomain(ex);
		}
	}

	private static void apply(Runnable action) {
		try {
			action.run();
		}
		catch (OrderDomainException ex) {
			throw OrderErrors.fromDomain(ex);
		}
	}

	@FunctionalInterface
	private interface Transition {
		boolean run();
	}

}
