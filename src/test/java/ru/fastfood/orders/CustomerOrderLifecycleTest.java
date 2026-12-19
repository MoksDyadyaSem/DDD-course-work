package ru.fastfood.orders;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import ru.fastfood.orders.domain.CustomerOrder;
import ru.fastfood.orders.domain.CustomerOrderItem;
import ru.fastfood.orders.domain.MenuDish;
import ru.fastfood.orders.domain.OrderDomainException;
import ru.fastfood.orders.domain.OrderStatus;

class CustomerOrderLifecycleTest {

	private static final OffsetDateTime NOW = OffsetDateTime.parse("2026-12-19T13:00:00+03:00");
	private static final MenuDish BURGER = new MenuDish(1, "Бургер классический", new BigDecimal("350.00"), true);
	private static final MenuDish CHEESE = new MenuDish(2, "Чизбургер", new BigDecimal("390.00"), true);

	private CustomerOrder order;

	@BeforeEach
	void setUp() {
		CustomerOrder draft = CustomerOrder.draft(NOW);
		draft.addItem(BURGER, 1);
		draft.addItem(CHEESE, 1);
		order = CustomerOrder.restore(
				7L,
				draft.getStatus(),
				draft.getTotalAmount(),
				draft.getCreatedAt(),
				null, null, null, null, null,
				List.of(
						copy(1L, draft.getItems().get(0)),
						copy(2L, draft.getItems().get(1))));
	}

	@Test
	void firstPreparedItemDoesNotMakeOrderReady() {
		order.place(NOW.plusMinutes(1));
		order.start(NOW.plusMinutes(2));
		order.prepareItem(1L, NOW.plusMinutes(3));

		assertEquals(OrderStatus.COOKING, order.getStatus());
		assertTrue(order.getItems().get(0).isPrepared());
		assertFalse(order.getItems().get(1).isPrepared());
		assertEquals(new BigDecimal("740.00"), order.getTotalAmount());
	}

	@Test
	void secondPreparedItemMakesOrderReady() {
		order.place(NOW.plusMinutes(1));
		order.start(NOW.plusMinutes(2));
		order.prepareItem(1L, NOW.plusMinutes(3));
		order.prepareItem(2L, NOW.plusMinutes(4));

		assertEquals(OrderStatus.READY, order.getStatus());
		assertEquals(NOW.plusMinutes(4), order.getReadyAt());
	}

	@Test
	void cancelAfterStartIsRejected() {
		order.place(NOW.plusMinutes(1));
		order.start(NOW.plusMinutes(2));

		OrderDomainException ex = assertThrows(OrderDomainException.class, () -> order.cancel(NOW.plusMinutes(3)));
		assertEquals(OrderDomainException.Kind.CANCEL_AFTER_COOKING, ex.getKind());
		assertEquals("Отмена запрещена после начала приготовления", ex.getMessage());
		assertEquals(OrderStatus.COOKING, order.getStatus());
	}

	@Test
	void completedOrderCannotBeCancelled() {
		order.place(NOW.plusMinutes(1));
		order.start(NOW.plusMinutes(2));
		order.prepareItem(1L, NOW.plusMinutes(3));
		order.prepareItem(2L, NOW.plusMinutes(4));
		order.complete(NOW.plusMinutes(5));

		OrderDomainException ex = assertThrows(OrderDomainException.class, () -> order.cancel(NOW.plusMinutes(6)));
		assertEquals(OrderDomainException.Kind.CANCEL_AFTER_COOKING, ex.getKind());
		assertEquals("Выданный заказ нельзя отменить", ex.getMessage());
		assertEquals(OrderStatus.COMPLETED, order.getStatus());
	}

	@Test
	void placedOrderCannotChangeItems() {
		order.place(NOW.plusMinutes(1));

		OrderDomainException add = assertThrows(OrderDomainException.class, () -> order.addItem(BURGER, 1));
		OrderDomainException change = assertThrows(OrderDomainException.class, () -> order.changeItem(1L, 2));
		OrderDomainException remove = assertThrows(OrderDomainException.class, () -> order.removeItem(1L));
		assertEquals(OrderDomainException.Kind.NOT_DRAFT, add.getKind());
		assertEquals(OrderDomainException.Kind.NOT_DRAFT, change.getKind());
		assertEquals(OrderDomainException.Kind.NOT_DRAFT, remove.getKind());
	}

	@Test
	void emptyDraftCannotBePlaced() {
		CustomerOrder empty = CustomerOrder.draft(NOW);
		OrderDomainException ex = assertThrows(OrderDomainException.class, () -> empty.place(NOW));
		assertEquals(OrderDomainException.Kind.EMPTY_ORDER, ex.getKind());
	}

	@Test
	void completeBeforeReadyIsRejected() {
		order.place(NOW.plusMinutes(1));
		order.start(NOW.plusMinutes(2));
		order.prepareItem(1L, NOW.plusMinutes(3));

		OrderDomainException ex = assertThrows(OrderDomainException.class, () -> order.complete(NOW.plusMinutes(4)));
		assertEquals(OrderDomainException.Kind.NOT_READY, ex.getKind());
	}

	@Test
	void snapshotKeepsNameAndPrice() {
		assertEquals("Бургер классический", order.getItems().get(0).getDishName());
		assertEquals(new BigDecimal("350.00"), order.getItems().get(0).getUnitPrice());
		assertEquals(new BigDecimal("350.00"), order.getItems().get(0).lineAmount());
	}

	private static CustomerOrderItem copy(long id, CustomerOrderItem item) {
		return new CustomerOrderItem(id, item.getDishId(), item.getDishName(), item.getUnitPrice(), item.getQuantity(),
				item.isPrepared());
	}

}
