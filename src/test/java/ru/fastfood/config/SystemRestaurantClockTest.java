package ru.fastfood.config;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;

import org.junit.jupiter.api.Test;

class SystemRestaurantClockTest {

	@Test
	void restaurantDateFollowsMoscowZone() {
		SystemRestaurantClock clock = new SystemRestaurantClock(ZoneId.of("Europe/Moscow"));
		OffsetDateTime now = clock.now();
		assertEquals(ZoneId.of("Europe/Moscow"), clock.zone());
		assertEquals(now.toLocalDate(), clock.restaurantDate());
		assertEquals(LocalDate.now(ZoneId.of("Europe/Moscow")), clock.restaurantDate());
		assertEquals("+03:00", now.getOffset().getId());
	}

}
