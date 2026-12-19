package ru.fastfood.inventory.web;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import ru.fastfood.inventory.application.InventoryQueryService;
import ru.fastfood.inventory.application.InventoryViews.ProductView;

@RestController
public class ProductController {

	private final InventoryQueryService queries;

	public ProductController(InventoryQueryService queries) {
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
