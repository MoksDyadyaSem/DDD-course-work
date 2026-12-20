package ru.fastfood.orders.port.out;

import java.util.List;
import java.util.Optional;

import ru.fastfood.orders.domain.MenuDish;

public interface MenuDishRepository {

	List<MenuDish> findActive();

	Optional<MenuDish> findById(long id);

}
