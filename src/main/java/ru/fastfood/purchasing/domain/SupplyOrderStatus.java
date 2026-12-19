package ru.fastfood.purchasing.domain;

public enum SupplyOrderStatus {
	DRAFT,
	SENT,
	CONFIRMED,
	REJECTED;

	public boolean alreadySent() {
		return this != DRAFT;
	}
}
