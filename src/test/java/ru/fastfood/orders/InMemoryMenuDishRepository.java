package ru.fastfood.orders;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import ru.fastfood.orders.domain.MenuDish;
import ru.fastfood.orders.port.out.MenuDishRepository;

public final class InMemoryMenuDishRepository implements MenuDishRepository {

	private final List<MenuDish> dishes = List.of(
			new MenuDish(1, "Бургер классический", new BigDecimal("350.00"), true),
			new MenuDish(2, "Чизбургер", new BigDecimal("390.00"), true),
			new MenuDish(3, "Картофель фри", new BigDecimal("150.00"), true));

	@Override
	public List<MenuDish> findActive() {
		return dishes.stream().filter(MenuDish::active).toList();
	}

	@Override
	public Optional<MenuDish> findById(long id) {
		return dishes.stream().filter(dish -> dish.id() == id).findFirst();
	}

}
