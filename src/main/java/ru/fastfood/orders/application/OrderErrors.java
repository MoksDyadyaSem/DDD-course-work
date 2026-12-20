package ru.fastfood.orders.application;

import ru.fastfood.orders.domain.OrderDomainException;
import ru.fastfood.shared.BusinessException;

final class  OrderErrors {

	private OrderErrors() {
	}

	static BusinessException notFound(String message) {
		return new BusinessException(404, "NOT_FOUND", message);
	}

	static BusinessException dishNotFound() {
		return new BusinessException(404, "DISH_NOT_FOUND", "Блюдо не найдено");
	}

	static BusinessException validation(String message) {
		return new BusinessException(400, "VALIDATION_ERROR", message);
	}

	static BusinessException fromDomain(OrderDomainException ex) {
		return switch (ex.getKind()) {
			case NOT_DRAFT -> new BusinessException(409, "ORDER_NOT_DRAFT", ex.getMessage());
			case INVALID_TRANSITION -> new BusinessException(409, "ORDER_INVALID_TRANSITION", ex.getMessage());
			case EMPTY_ORDER -> new BusinessException(409, "EMPTY_CUSTOMER_ORDER", ex.getMessage());
			case NOT_READY -> new BusinessException(409, "ORDER_NOT_READY", ex.getMessage());
			case CANCEL_AFTER_COOKING -> new BusinessException(409, "CANCEL_AFTER_COOKING", ex.getMessage());
			case ITEM_ALREADY_PREPARED -> new BusinessException(409, "ITEM_ALREADY_PREPARED", ex.getMessage());
			case ITEM_NOT_FOUND -> new BusinessException(404, "NOT_FOUND", ex.getMessage());
			case INVALID_QUANTITY -> new BusinessException(400, "VALIDATION_ERROR", ex.getMessage());
		};
	}

}
