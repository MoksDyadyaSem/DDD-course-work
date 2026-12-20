package ru.fastfood.inventory.application;

import java.util.Map;

import ru.fastfood.shared.BusinessException;

final class InventoryErrors {

	private InventoryErrors() {
	}

	static BusinessException productNotFound(long productId) {
		return new BusinessException(404, "PRODUCT_NOT_FOUND", "Продукт не найден", Map.of("productId", productId));
	}
}
