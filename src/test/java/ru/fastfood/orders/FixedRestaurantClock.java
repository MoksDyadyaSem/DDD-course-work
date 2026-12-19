package ru.fastfood.orders;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;

import ru.fastfood.shared.port.RestaurantClock;

public final class FixedRestaurantClock implements RestaurantClock {

	public static final ZoneId MOSCOW = ZoneId.of("Europe/Moscow");

	private final OffsetDateTime now;

	public FixedRestaurantClock(OffsetDateTime now) {
		this.now = now;
	}

	@Override
	public ZoneId zone() {
		return MOSCOW;
	}

	@Override
	public LocalDate restaurantDate() {
		return now.toLocalDate();
	}

	@Override
	public OffsetDateTime now() {
		return now;
	}

}
