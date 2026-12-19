package ru.fastfood.orders.adapter.web;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import ru.fastfood.orders.application.MenuDishView;
import ru.fastfood.orders.application.OrderQueryHandler;

@RestController
public class MenuController {

	private final OrderQueryHandler queries;

	public MenuController(OrderQueryHandler queries) {
		this.queries = queries;
	}

	@GetMapping("/api/menu")
	public List<MenuDishView> menu() {
		return queries.menu();
	}

}
