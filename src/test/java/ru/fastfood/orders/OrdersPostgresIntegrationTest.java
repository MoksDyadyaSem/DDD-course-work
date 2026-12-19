package ru.fastfood.orders;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.jayway.jsonpath.JsonPath;

/**
 * Strict opt-in PostgreSQL check. The class is disabled unless
 * FASTFOOD_TEST_POSTGRES_URL is set, so Spring and Flyway do not start otherwise.
 * Creates and deletes only this test's order rows.
 */
@SpringBootTest(properties = {
		"fastfood.clickhouse.enabled=false",
		"fastfood.analytics.poll-interval-ms=3600000"
})
@AutoConfigureMockMvc
@ActiveProfiles("postgres")
@EnabledIfEnvironmentVariable(named = "FASTFOOD_TEST_POSTGRES_URL", matches = ".+")
class OrdersPostgresIntegrationTest {

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcTemplate jdbc;

	private final List<Long> createdOrders = new ArrayList<>();

	@DynamicPropertySource
	static void postgresDatasource(DynamicPropertyRegistry registry) {
		registry.add("JDBC_URL", () -> System.getenv("FASTFOOD_TEST_POSTGRES_URL"));
		String user = System.getenv("FASTFOOD_TEST_POSTGRES_USER");
		String password = System.getenv("FASTFOOD_TEST_POSTGRES_PASSWORD");
		if (user != null && !user.isBlank()) {
			registry.add("DB_USER", () -> user);
		}
		if (password != null) {
			registry.add("DB_PASSWORD", () -> password);
		}
	}

	@AfterEach
	void tearDown() {
		for (Long orderId : createdOrders) {
			jdbc.update("DELETE FROM analytics_outbox WHERE order_id = ?", orderId);
			jdbc.update("DELETE FROM customer_order_item WHERE customer_order_id = ?", orderId);
			jdbc.update("DELETE FROM customer_order WHERE id = ?", orderId);
		}
		createdOrders.clear();
	}

	@Test
	void createTwoDishOrderThroughCompleteWritesSingleOutboxRow() throws Exception {
		MvcResult created = mockMvc.perform(post("/api/orders"))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.status").value("DRAFT"))
				.andReturn();
		long orderId = ((Number) JsonPath.read(created.getResponse().getContentAsString(), "$.id")).longValue();
		createdOrders.add(orderId);

		long firstDish = dishId(0);
		long secondDish = dishId(1);
		addItem(orderId, firstDish);
		MvcResult withTwo = addItem(orderId, secondDish);
		assertEquals(2, ((List<?>) JsonPath.read(withTwo.getResponse().getContentAsString(), "$.items")).size());

		mockMvc.perform(post("/api/orders/" + orderId + "/place"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("PLACED"));
		mockMvc.perform(post("/api/orders/" + orderId + "/start"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("COOKING"));
		mockMvc.perform(post("/api/orders/" + orderId + "/cancel"))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("CANCEL_AFTER_COOKING"));

		List<Integer> itemIds = itemIds(orderId);
		mockMvc.perform(post("/api/orders/" + orderId + "/items/" + itemIds.get(0) + "/prepare"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("COOKING"));
		mockMvc.perform(post("/api/orders/" + orderId + "/items/" + itemIds.get(1) + "/prepare"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("READY"));
		mockMvc.perform(post("/api/orders/" + orderId + "/complete"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("COMPLETED"));

		assertEquals("COMPLETED", jdbc.queryForObject(
				"SELECT status FROM customer_order WHERE id = ?", String.class, orderId));
		assertEquals(1, outboxCount(orderId));

		mockMvc.perform(post("/api/orders/" + orderId + "/complete"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("COMPLETED"));
		assertEquals(1, outboxCount(orderId));
	}

	private MvcResult addItem(long orderId, long dishId) throws Exception {
		return mockMvc.perform(post("/api/orders/" + orderId + "/items")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"dishId\":" + dishId + ",\"quantity\":1}"))
				.andExpect(status().isOk())
				.andReturn();
	}

	private long dishId(int index) throws Exception {
		MvcResult menu = mockMvc.perform(get("/api/menu")).andExpect(status().isOk()).andReturn();
		Number id = JsonPath.read(menu.getResponse().getContentAsString(), "$[" + index + "].id");
		return id.longValue();
	}

	private List<Integer> itemIds(long orderId) throws Exception {
		MvcResult order = mockMvc.perform(get("/api/orders/" + orderId)).andExpect(status().isOk()).andReturn();
		return JsonPath.read(order.getResponse().getContentAsString(), "$.items[*].id");
	}

	private int outboxCount(long orderId) {
		Integer count = jdbc.queryForObject(
				"SELECT COUNT(*) FROM analytics_outbox WHERE order_id = ?", Integer.class, orderId);
		return count == null ? 0 : count;
	}

}
