package ru.fastfood.inventory.domain;

import java.math.BigDecimal;
import java.time.LocalDate;

public final class ExpiryRules {

	private ExpiryRules() {
	}

	public static boolean expired(LocalDate expiryDate, LocalDate restaurantDate) {
		return expiryDate.isBefore(restaurantDate);
	}

	public static boolean usable(boolean writtenOff, BigDecimal quantity, LocalDate expiryDate, LocalDate restaurantDate) {
		return !writtenOff
				&& quantity.compareTo(BigDecimal.ZERO) > 0
				&& !expired(expiryDate, restaurantDate);
	}
}
