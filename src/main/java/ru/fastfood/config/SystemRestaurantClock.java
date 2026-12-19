package ru.fastfood.config;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;

import ru.fastfood.shared.port.RestaurantClock;

public final class SystemRestaurantClock implements RestaurantClock {

	private final ZoneId zone;

	public SystemRestaurantClock(ZoneId zone) {
		this.zone = zone;
	}

	@Override
	public ZoneId zone() {
		return zone;
	}

	@Override
	public LocalDate restaurantDate() {
		return now().toLocalDate();
	}

	@Override
	public OffsetDateTime now() {
		return OffsetDateTime.now(zone);
	}

}
