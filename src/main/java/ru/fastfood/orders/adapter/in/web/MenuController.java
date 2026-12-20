package ru.fastfood.orders.adapter.in.web;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import ru.fastfood.orders.port.in.MenuDishView;
import ru.fastfood.orders.port.in.MenuQueryPort;

@RestController
public class MenuController {

	private final MenuQueryPort queries;

	public MenuController(MenuQueryPort queries) {
		this.queries = queries;
	}

	@GetMapping("/api/menu")
	public List<MenuDishView> menu() {
		return queries.menu();
	}

}
