package ru.fastfood.orders.port.in;

import java.math.BigDecimal;

public record MenuDishView(long id, String name, BigDecimal price, boolean active) {
}
