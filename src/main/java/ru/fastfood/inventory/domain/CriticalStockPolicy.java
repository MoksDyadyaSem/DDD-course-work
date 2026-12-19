package ru.fastfood.inventory.domain;

import java.math.BigDecimal;

public final class CriticalStockPolicy {

	private CriticalStockPolicy() {
	}

	public static boolean crossedBelow(BigDecimal usableBefore, BigDecimal usableAfter, BigDecimal threshold) {
		return usableBefore.compareTo(threshold) >= 0 && usableAfter.compareTo(threshold) < 0;
	}

	public static boolean belowThreshold(BigDecimal usable, BigDecimal threshold) {
		return usable.compareTo(threshold) < 0;
	}
}
