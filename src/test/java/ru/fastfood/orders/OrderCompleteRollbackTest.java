package ru.fastfood.orders;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.jayway.jsonpath.JsonPath;

import ru.fastfood.shared.port.CompletedOrderSink;

@SpringBootTest(properties = {
		"fastfood.clickhouse.enabled=false",
		"fastfood.analytics.poll-interval-ms=3600000"
})
@AutoConfigureMockMvc
@Import(OrderCompleteRollbackTest.FailingSinkConfiguration.class)
class OrderCompleteRollbackTest {

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcTemplate jdbc;

	private final List<Long> createdOrders = new ArrayList<>();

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
	void sinkFailureRollsBackCompletedStatus() throws Exception {
		long orderId = readyOrder();

		mockMvc.perform(post("/api/orders/" + orderId + "/complete"))
				.andExpect(status().isConflict());

		assertEquals("READY", jdbc.queryForObject("SELECT status FROM customer_order WHERE id = ?", String.class, orderId));
		Integer outbox = jdbc.queryForObject(
				"SELECT COUNT(*) FROM analytics_outbox WHERE order_id = ?", Integer.class, orderId);
		assertEquals(0, outbox);
	}

	private long readyOrder() throws Exception {
		MvcResult created = mockMvc.perform(post("/api/orders")).andExpect(status().isCreated()).andReturn();
		Number id = JsonPath.read(created.getResponse().getContentAsString(), "$.id");
		createdOrders.add(id.longValue());
		MvcResult menu = mockMvc.perform(get("/api/menu")).andExpect(status().isOk()).andReturn();
		Number dishId = JsonPath.read(menu.getResponse().getContentAsString(), "$[0].id");
		mockMvc.perform(post("/api/orders/" + id.longValue() + "/items")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"dishId\":" + dishId.longValue() + ",\"quantity\":1}"))
				.andExpect(status().isOk());
		mockMvc.perform(post("/api/orders/" + id.longValue() + "/place")).andExpect(status().isOk());
		mockMvc.perform(post("/api/orders/" + id.longValue() + "/start")).andExpect(status().isOk());
		MvcResult order = mockMvc.perform(get("/api/orders/" + id.longValue())).andExpect(status().isOk()).andReturn();
		Number itemId = JsonPath.read(order.getResponse().getContentAsString(), "$.items[0].id");
		mockMvc.perform(post("/api/orders/" + id.longValue() + "/items/" + itemId.longValue() + "/prepare"))
				.andExpect(status().isOk());
		return id.longValue();
	}

	static class FailingSinkConfiguration {

		@Bean
		@Primary
		CompletedOrderSink failingCompletedOrderSink() {
			return new CompletedOrderSink() {
				@Override
				public void publish(long orderId, OffsetDateTime completedAt, BigDecimal totalAmount) {
					throw new DataIntegrityViolationException("outbox constraint rejected the completion fact");
				}
			};
		}

	}

}
