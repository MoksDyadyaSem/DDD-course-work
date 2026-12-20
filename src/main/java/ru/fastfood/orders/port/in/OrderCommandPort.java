package ru.fastfood.orders.port.in;

public interface OrderCommandPort {

	OrderView createDraft();

	OrderView addItem(long orderId, long dishId, int quantity);

	OrderView changeItem(long orderId, long itemId, int quantity);

	OrderView removeItem(long orderId, long itemId);

	OrderView place(long orderId);

	OrderView start(long orderId);

	OrderView prepareItem(long orderId, long itemId);

	OrderView complete(long orderId);

	OrderView cancel(long orderId);

}
