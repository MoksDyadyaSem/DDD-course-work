package ru.fastfood.shared.port;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;

public interface RestaurantClock {

	ZoneId zone();

	LocalDate restaurantDate();

	OffsetDateTime now();

}
