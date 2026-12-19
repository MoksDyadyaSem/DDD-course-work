package ru.fastfood.purchasing.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;

public final class SupplyQuantities {

	private SupplyQuantities() {
	}

	public static boolean isPositive(BigDecimal value) {
		return value != null && value.compareTo(BigDecimal.ZERO) > 0;
	}

	public static boolean exceedsScale(BigDecimal value) {
		return value != null && value.stripTrailingZeros().scale() > 3;
	}

	public static BigDecimal normalize(BigDecimal value) {
		return value.setScale(3, RoundingMode.UNNECESSARY);
	}
}
