package ru.fastfood.config;

import java.time.ZoneId;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import ru.fastfood.shared.port.RestaurantClock;

@Configuration
public class ClockConfiguration {

	@Bean
	@ConditionalOnMissingBean(RestaurantClock.class)
	RestaurantClock restaurantClock(@Value("${fastfood.timezone:Europe/Moscow}") String timezone) {
		return new SystemRestaurantClock(ZoneId.of(timezone));
	}

}
