package ru.fastfood.orders;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import ru.fastfood.orders.application.OrderCommandHandler;
import ru.fastfood.orders.application.OrderView;
import ru.fastfood.shared.BusinessException;

class OrderCommandHandlerTest {

	private static final OffsetDateTime NOW = OffsetDateTime.parse("2026-12-19T13:00:00+03:00");

	private InMemoryCustomerOrderRepository orders;
	private OrderCommandHandler commands;
	private RecordingCompletedOrderSink sink;

	@BeforeEach
	void setUp() {
		orders = new InMemoryCustomerOrderRepository();
		sink = new RecordingCompletedOrderSink();
		commands = new OrderCommandHandler(
				orders,
				new InMemoryMenuDishRepository(),
				new FixedRestaurantClock(NOW),
				sink);
	}

	@Test
	void twoItemOrderNeedsBothPreparedBeforeReadyAndComplete() {
		OrderView draft = commands.createDraft();
		commands.addItem(draft.id(), 1, 1);
		OrderView withTwo = commands.addItem(draft.id(), 2, 1);
		commands.place(draft.id());
		commands.start(draft.id());

		OrderView afterFirst = commands.prepareItem(draft.id(), withTwo.items().get(0).id());
		assertEquals("COOKING", afterFirst.status());

		BusinessException earlyComplete = assertThrows(BusinessException.class, () -> commands.complete(draft.id()));
		assertEquals(409, earlyComplete.getStatus());
		assertEquals("ORDER_NOT_READY", earlyComplete.getCode());

		OrderView ready = commands.prepareItem(draft.id(), withTwo.items().get(1).id());
		assertEquals("READY", ready.status());
		assertEquals(new BigDecimal("740.00"), ready.totalAmount());

		OrderView completed = commands.complete(draft.id());
		assertEquals("COMPLETED", completed.status());
		assertEquals(1, sink.published().size());
		assertEquals(draft.id(), sink.published().get(0).orderId());
	}

	@Test
	void cancelAfterStartIsForbidden() {
		OrderView draft = twoItemPlacedAndStarted();
		BusinessException ex = assertThrows(BusinessException.class, () -> commands.cancel(draft.id()));
		assertEquals(409, ex.getStatus());
		assertEquals("CANCEL_AFTER_COOKING", ex.getCode());
		assertEquals("Отмена запрещена после начала приготовления", ex.getMessage());
		assertEquals("COOKING", orders.findById(draft.id()).orElseThrow().getStatus().name());
	}

	@Test
	void completedOrderCancelKeepsCompletedStatusAndIssuedMessage() {
		OrderView ready = readyTwoItemOrder();
		commands.complete(ready.id());

		BusinessException ex = assertThrows(BusinessException.class, () -> commands.cancel(ready.id()));
		assertEquals(409, ex.getStatus());
		assertEquals("CANCEL_AFTER_COOKING", ex.getCode());
		assertEquals("Выданный заказ нельзя отменить", ex.getMessage());
		assertEquals("COMPLETED", orders.findById(ready.id()).orElseThrow().getStatus().name());
	}

	@Test
	void placedOrderRejectsItemChanges() {
		OrderView draft = commands.createDraft();
		OrderView placed = commands.addItem(draft.id(), 1, 1);
		commands.place(draft.id());

		BusinessException add = assertThrows(BusinessException.class, () -> commands.addItem(draft.id(), 2, 1));
		BusinessException change = assertThrows(BusinessException.class,
				() -> commands.changeItem(draft.id(), placed.items().get(0).id(), 2));
		BusinessException remove = assertThrows(BusinessException.class,
				() -> commands.removeItem(draft.id(), placed.items().get(0).id()));
		assertEquals("ORDER_NOT_DRAFT", add.getCode());
		assertEquals("ORDER_NOT_DRAFT", change.getCode());
		assertEquals("ORDER_NOT_DRAFT", remove.getCode());
	}

	@Test
	void emptyPlaceIsRejected() {
		OrderView draft = commands.createDraft();
		BusinessException ex = assertThrows(BusinessException.class, () -> commands.place(draft.id()));
		assertEquals(409, ex.getStatus());
		assertEquals("EMPTY_CUSTOMER_ORDER", ex.getCode());
	}

	@Test
	void repeatedCompletePublishesOutboxOnce() {
		OrderView ready = readyTwoItemOrder();
		commands.complete(ready.id());
		OrderView again = commands.complete(ready.id());

		assertEquals("COMPLETED", again.status());
		assertEquals(1, sink.published().size());
	}

	@Test
	void completeSucceedsWithoutTouchingClickHouse() {
		OrderView ready = readyTwoItemOrder();
		OrderView completed = commands.complete(ready.id());

		assertEquals("COMPLETED", completed.status());
		assertEquals(1, sink.published().size());
		assertEquals(false, sink.clickHouseTouched());
	}

	@Test
	void cancelDraftAndPlacedAreAllowedAndIdempotent() {
		OrderView draft = commands.createDraft();
		assertEquals("CANCELLED", commands.cancel(draft.id()).status());
		assertEquals("CANCELLED", commands.cancel(draft.id()).status());

		OrderView second = commands.createDraft();
		commands.addItem(second.id(), 1, 1);
		commands.place(second.id());
		assertEquals("CANCELLED", commands.cancel(second.id()).status());
		assertEquals(0, sink.published().size());
	}

	private OrderView twoItemPlacedAndStarted() {
		OrderView draft = commands.createDraft();
		commands.addItem(draft.id(), 1, 1);
		commands.addItem(draft.id(), 2, 1);
		commands.place(draft.id());
		return commands.start(draft.id());
	}

	private OrderView readyTwoItemOrder() {
		OrderView started = twoItemPlacedAndStarted();
		commands.prepareItem(started.id(), started.items().get(0).id());
		return commands.prepareItem(started.id(), started.items().get(1).id());
	}

}
