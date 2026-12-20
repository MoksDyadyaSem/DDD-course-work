package ru.fastfood.web;

import java.time.format.DateTimeFormatter;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import ru.fastfood.shared.port.RestaurantClock;

@RestController
public class ClockController {

    private static final DateTimeFormatter DATE = DateTimeFormatter.ISO_LOCAL_DATE;
    private static final DateTimeFormatter NOW = DateTimeFormatter.ISO_OFFSET_DATE_TIME;

    private final RestaurantClock clock;

    public ClockController(RestaurantClock clock) {
        this.clock = clock;
    }

    @GetMapping("/api/clock")
    public ClockResponse clock() {
        return new ClockResponse(
                clock.zone().getId(),
                clock.restaurantDate().format(DATE),
                clock.now().format(NOW));
    }

    public record ClockResponse(String timezone, String restaurantDate, String now) {
    }

}
