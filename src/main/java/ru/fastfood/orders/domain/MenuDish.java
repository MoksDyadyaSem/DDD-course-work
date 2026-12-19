package ru.fastfood.orders.domain;

import java.math.BigDecimal;

public record MenuDish(long id, String name, BigDecimal price, boolean active) {
}
