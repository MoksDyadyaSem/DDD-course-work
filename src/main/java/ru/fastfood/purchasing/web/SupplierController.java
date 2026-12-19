package ru.fastfood.purchasing.web;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import ru.fastfood.purchasing.application.SupplyService;
import ru.fastfood.purchasing.application.SupplyViews.SupplierView;

@RestController
public class SupplierController {

	private final SupplyService supplies;

	public SupplierController(SupplyService supplies) {
		this.supplies = supplies;
	}

	@GetMapping("/api/suppliers")
	public List<SupplierView> list() {
		return supplies.listActiveSuppliers();
	}
}
