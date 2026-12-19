package ru.fastfood.web;

import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
class ClockControllerTest {

	@Autowired
	private MockMvc mockMvc;

	@Test
	void clockReturnsMoscowRestaurantDate() throws Exception {
		mockMvc.perform(get("/api/clock"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.timezone").value("Europe/Moscow"))
				.andExpect(jsonPath("$.restaurantDate").value(matchesPattern("\\d{4}-\\d{2}-\\d{2}")))
				.andExpect(jsonPath("$.now").value(matchesPattern("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}.*\\+03:00")));
	}

}
