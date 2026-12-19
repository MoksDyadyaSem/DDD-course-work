package ru.fastfood.inventory.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;

public final class Quantities {

	public static final int SCALE = 3;

	private Quantities() {
	}

	public static BigDecimal normalize(BigDecimal value) {
		if (value == null) {
			throw new IllegalArgumentException("quantity is required");
		}
		if (value.scale() > SCALE) {
			throw new IllegalArgumentException("quantity scale exceeds 3");
		}
		return value.setScale(SCALE, RoundingMode.UNNECESSARY);
	}

	public static boolean isPositive(BigDecimal value) {
		return value != null && value.compareTo(BigDecimal.ZERO) > 0;
	}

	public static boolean isNonNegative(BigDecimal value) {
		return value != null && value.compareTo(BigDecimal.ZERO) >= 0;
	}

	public static boolean exceedsScale(BigDecimal value) {
		return value != null && value.stripTrailingZeros().scale() > SCALE;
	}

	public static BigDecimal zero() {
		return BigDecimal.ZERO.setScale(SCALE, RoundingMode.UNNECESSARY);
	}

	public static BigDecimal min(BigDecimal left, BigDecimal right) {
		return left.compareTo(right) <= 0 ? left : right;
	}
}
