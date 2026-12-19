package ru.fastfood.orders.domain;

public class OrderDomainException extends RuntimeException {

	public enum Kind {
		NOT_DRAFT,
		INVALID_TRANSITION,
		EMPTY_ORDER,
		NOT_READY,
		CANCEL_AFTER_COOKING,
		ITEM_ALREADY_PREPARED,
		ITEM_NOT_FOUND,
		INVALID_QUANTITY
	}

	private final Kind kind;

	public OrderDomainException(Kind kind, String message) {
		super(message);
		this.kind = kind;
	}

	public Kind getKind() {
		return kind;
	}

}
