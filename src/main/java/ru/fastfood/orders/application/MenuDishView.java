package ru.fastfood.orders.application;

import java.math.BigDecimal;

public record MenuDishView(long id, String name, BigDecimal price, boolean active) {
}
