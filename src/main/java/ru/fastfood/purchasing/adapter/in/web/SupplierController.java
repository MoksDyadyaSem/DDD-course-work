package ru.fastfood.purchasing.adapter.in.web;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import ru.fastfood.purchasing.port.in.SupplyQueryPort;
import ru.fastfood.purchasing.port.in.SupplyViews.SupplierView;

@RestController
public class SupplierController {

	private final SupplyQueryPort supplies;

	public SupplierController(SupplyQueryPort supplies) {
		this.supplies = supplies;
	}

	@GetMapping("/api/suppliers")
	public List<SupplierView> list() {
		return supplies.listActiveSuppliers();
	}
}
