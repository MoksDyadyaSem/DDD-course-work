package ru.fastfood.inventory.adapter.in.web;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import ru.fastfood.inventory.port.in.InventoryQueryPort;
import ru.fastfood.inventory.port.in.InventoryViews.ProductView;

@RestController
public class ProductController {

	private final InventoryQueryPort queries;

	public ProductController(InventoryQueryPort queries) {
		this.queries = queries;
	}

	@GetMapping("/api/products")
	public List<ProductView> list() {
		return queries.listProducts();
	}

	@GetMapping("/api/products/{id}")
	public ProductView get(@PathVariable long id) {
		return queries.getProduct(id);
	}
}
