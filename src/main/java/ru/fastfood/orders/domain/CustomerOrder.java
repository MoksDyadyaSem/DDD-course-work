package ru.fastfood.orders.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

public final class CustomerOrder {

    private Long id;
    private OrderStatus status;
    private BigDecimal totalAmount;
    private final OffsetDateTime createdAt;
    private OffsetDateTime placedAt;
    private OffsetDateTime cookingStartedAt;
    private OffsetDateTime readyAt;
    private OffsetDateTime completedAt;
    private OffsetDateTime cancelledAt;
    private final List<CustomerOrderItem> items;

    private CustomerOrder(Long id, OrderStatus status, BigDecimal totalAmount, OffsetDateTime createdAt,
                          OffsetDateTime placedAt, OffsetDateTime cookingStartedAt, OffsetDateTime readyAt, OffsetDateTime completedAt,
                          OffsetDateTime cancelledAt, List<CustomerOrderItem> items) {
        this.id = id;
        this.status = status;
        this.totalAmount = totalAmount;
        this.createdAt = createdAt;
        this.placedAt = placedAt;
        this.cookingStartedAt = cookingStartedAt;
        this.readyAt = readyAt;
        this.completedAt = completedAt;
        this.cancelledAt = cancelledAt;
        this.items = items;
    }

    public static CustomerOrder draft(OffsetDateTime now) {
        return new CustomerOrder(null, OrderStatus.DRAFT, BigDecimal.ZERO.setScale(2), now, null, null, null, null, null,
                new ArrayList<>());
    }

    public static CustomerOrder restore(long id, OrderStatus status, BigDecimal totalAmount, OffsetDateTime createdAt,
                                        OffsetDateTime placedAt, OffsetDateTime cookingStartedAt, OffsetDateTime readyAt, OffsetDateTime completedAt,
                                        OffsetDateTime cancelledAt, List<CustomerOrderItem> items) {
        return new CustomerOrder(id, status, money(totalAmount), createdAt, placedAt, cookingStartedAt, readyAt,
                completedAt, cancelledAt, new ArrayList<>(items));
    }

    public Long getId() {
        return id;
    }

    public void assignId(long id) {
        this.id = id;
    }

    public OrderStatus getStatus() {
        return status;
    }

    public BigDecimal getTotalAmount() {
        return totalAmount;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public OffsetDateTime getPlacedAt() {
        return placedAt;
    }

    public OffsetDateTime getCookingStartedAt() {
        return cookingStartedAt;
    }

    public OffsetDateTime getReadyAt() {
        return readyAt;
    }

    public OffsetDateTime getCompletedAt() {
        return completedAt;
    }

    public OffsetDateTime getCancelledAt() {
        return cancelledAt;
    }

    public List<CustomerOrderItem> getItems() {
        return List.copyOf(items);
    }

    public void addItem(MenuDish dish, int quantity) {
        requireDraft();
        requirePositive(quantity);
        for (CustomerOrderItem item : items) {
            if (item.getDishId() == dish.id()) {
                item.increaseQuantity(quantity);
                recalculateTotal();
                return;
            }
        }
        items.add(CustomerOrderItem.snapshot(dish, quantity));
        recalculateTotal();
    }

    public void changeItem(long itemId, int quantity) {
        requireDraft();
        requirePositive(quantity);
        item(itemId).changeQuantity(quantity);
        recalculateTotal();
    }

    public void removeItem(long itemId) {
        requireDraft();
        CustomerOrderItem item = item(itemId);
        items.remove(item);
        recalculateTotal();
    }

    /**
     * @return true if the status changed
     */
    public boolean place(OffsetDateTime now) {
        if (status == OrderStatus.PLACED) {
            return false;
        }
        if (status != OrderStatus.DRAFT) {
            throw new OrderDomainException(OrderDomainException.Kind.INVALID_TRANSITION,
                    "Передать на кухню можно только черновик");
        }
        if (items.isEmpty()) {
            throw new OrderDomainException(OrderDomainException.Kind.EMPTY_ORDER, "Нельзя передать пустой заказ");
        }
        status = OrderStatus.PLACED;
        placedAt = now;
        return true;
    }

    /**
     * @return true if the status changed
     */
    public boolean start(OffsetDateTime now) {
        if (status == OrderStatus.COOKING) {
            return false;
        }
        if (status != OrderStatus.PLACED) {
            throw new OrderDomainException(OrderDomainException.Kind.INVALID_TRANSITION,
                    "Начать приготовление можно только после передачи на кухню");
        }
        status = OrderStatus.COOKING;
        cookingStartedAt = now;
        return true;
    }

    public void prepareItem(long itemId, OffsetDateTime now) {
        if (status != OrderStatus.COOKING) {
            throw new OrderDomainException(OrderDomainException.Kind.INVALID_TRANSITION,
                    "Готовность позиции отмечается только во время приготовления");
        }
        CustomerOrderItem item = item(itemId);
        if (item.isPrepared()) {
            throw new OrderDomainException(OrderDomainException.Kind.ITEM_ALREADY_PREPARED, "Позиция уже готова");
        }
        item.markPrepared();
        if (allPrepared()) {
            status = OrderStatus.READY;
            readyAt = now;
        }
    }

    /**
     * @return true if the status changed
     */
    public boolean complete(OffsetDateTime now) {
        if (status == OrderStatus.COMPLETED) {
            return false;
        }
        if (status != OrderStatus.READY) {
            throw new OrderDomainException(OrderDomainException.Kind.NOT_READY, "Выдать можно только готовый заказ");
        }
        status = OrderStatus.COMPLETED;
        completedAt = now;
        return true;
    }

    /**
     * @return true if the status changed
     */
    public boolean cancel(OffsetDateTime now) {
        if (status == OrderStatus.CANCELLED) {
            return false;
        }
        if (status == OrderStatus.COMPLETED) {
            throw new OrderDomainException(OrderDomainException.Kind.CANCEL_AFTER_COOKING,
                    "Выданный заказ нельзя отменить");
        }
        if (status == OrderStatus.COOKING || status == OrderStatus.READY) {
            throw new OrderDomainException(OrderDomainException.Kind.CANCEL_AFTER_COOKING,
                    "Отмена запрещена после начала приготовления");
        }
        if (status != OrderStatus.DRAFT && status != OrderStatus.PLACED) {
            throw new OrderDomainException(OrderDomainException.Kind.INVALID_TRANSITION, "Заказ нельзя отменить");
        }
        status = OrderStatus.CANCELLED;
        cancelledAt = now;
        return true;
    }

    private void requireDraft() {
        if (status != OrderStatus.DRAFT) {
            throw new OrderDomainException(OrderDomainException.Kind.NOT_DRAFT,
                    "Позиции можно менять только в черновике");
        }
    }

    private static void requirePositive(int quantity) {
        if (quantity <= 0) {
            throw new OrderDomainException(OrderDomainException.Kind.INVALID_QUANTITY,
                    "Количество должно быть положительным");
        }
    }

    private CustomerOrderItem item(long itemId) {
        for (CustomerOrderItem item : items) {
            if (item.getId() != null && item.getId() == itemId) {
                return item;
            }
        }
        throw new OrderDomainException(OrderDomainException.Kind.ITEM_NOT_FOUND, "Позиция заказа не найдена");
    }

    private boolean allPrepared() {
        if (items.isEmpty()) {
            return false;
        }
        for (CustomerOrderItem item : items) {
            if (!item.isPrepared()) {
                return false;
            }
        }
        return true;
    }

    private void recalculateTotal() {
        BigDecimal sum = BigDecimal.ZERO.setScale(2);
        for (CustomerOrderItem item : items) {
            sum = sum.add(item.lineAmount());
        }
        this.totalAmount = sum;
    }

    private static BigDecimal money(BigDecimal value) {
        return Objects.requireNonNull(value).setScale(2, RoundingMode.UNNECESSARY);
    }

}
