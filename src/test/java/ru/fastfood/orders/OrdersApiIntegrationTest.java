package ru.fastfood.orders;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.jayway.jsonpath.JsonPath;

@SpringBootTest(properties = {
		"fastfood.clickhouse.enabled=false",
		"fastfood.analytics.poll-interval-ms=3600000"
})
@AutoConfigureMockMvc
class OrdersApiIntegrationTest {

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
	void completeFromReadyWritesExactlyOneOutboxRow() throws Exception {
		long orderId = readyTwoItemOrder();

		mockMvc.perform(post("/api/orders/" + orderId + "/complete"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("COMPLETED"));

		assertEquals("COMPLETED", orderStatus(orderId));
		assertEquals(1, outboxCount(orderId));
	}

	@Test
	void repeatedCompleteKeepsSingleOutboxRow() throws Exception {
		long orderId = readyTwoItemOrder();

		mockMvc.perform(post("/api/orders/" + orderId + "/complete")).andExpect(status().isOk());
		mockMvc.perform(post("/api/orders/" + orderId + "/complete"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("COMPLETED"));

		assertEquals(1, outboxCount(orderId));
	}

	@Test
	void cancelledOrderDoesNotCreateOutbox() throws Exception {
		long orderId = createDraft();
		addItem(orderId, dishId(0), 1);
		mockMvc.perform(post("/api/orders/" + orderId + "/cancel"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("CANCELLED"));

		assertEquals(0, outboxCount(orderId));
		mockMvc.perform(post("/api/orders/" + orderId + "/complete"))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("ORDER_NOT_READY"));
		assertEquals("CANCELLED", orderStatus(orderId));
		assertEquals(0, outboxCount(orderId));
	}

	@Test
	void emptyPlaceAndEarlyCompleteAreRejectedOverHttp() throws Exception {
		long emptyId = createDraft();
		mockMvc.perform(post("/api/orders/" + emptyId + "/place"))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("EMPTY_CUSTOMER_ORDER"));

		long cookingId = cookingTwoItemOrder();
		mockMvc.perform(post("/api/orders/" + cookingId + "/complete"))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("ORDER_NOT_READY"));
		mockMvc.perform(post("/api/orders/" + cookingId + "/cancel"))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("CANCEL_AFTER_COOKING"))
				.andExpect(jsonPath("$.message").value("Отмена запрещена после начала приготовления"));
	}

	@Test
	void completedOrderCancelReturnsIssuedMessageAndKeepsStatus() throws Exception {
		long orderId = readyTwoItemOrder();
		mockMvc.perform(post("/api/orders/" + orderId + "/complete"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("COMPLETED"));

		mockMvc.perform(post("/api/orders/" + orderId + "/cancel"))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("CANCEL_AFTER_COOKING"))
				.andExpect(jsonPath("$.message").value("Выданный заказ нельзя отменить"));

		mockMvc.perform(get("/api/orders/" + orderId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("COMPLETED"));
		assertEquals("COMPLETED", orderStatus(orderId));
	}

	@Test
	void concurrentCompleteIsSerializedByRowLock() throws Exception {
		long orderId = readyTwoItemOrder();
		ExecutorService pool = Executors.newFixedThreadPool(2);
		CountDownLatch start = new CountDownLatch(1);
		try {
			Future<Integer> first = pool.submit(() -> completeStatus(orderId, start));
			Future<Integer> second = pool.submit(() -> completeStatus(orderId, start));
			start.countDown();
			assertEquals(200, first.get(10, TimeUnit.SECONDS));
			assertEquals(200, second.get(10, TimeUnit.SECONDS));
		}
		finally {
			pool.shutdownNow();
		}
		assertEquals("COMPLETED", orderStatus(orderId));
		assertEquals(1, outboxCount(orderId));
	}

	private int completeStatus(long orderId, CountDownLatch start) throws Exception {
		start.await(10, TimeUnit.SECONDS);
		return mockMvc.perform(post("/api/orders/" + orderId + "/complete"))
				.andReturn()
				.getResponse()
				.getStatus();
	}

	private long readyTwoItemOrder() throws Exception {
		long orderId = cookingTwoItemOrder();
		List<Integer> itemIds = itemIds(orderId);
		mockMvc.perform(post("/api/orders/" + orderId + "/items/" + itemIds.get(0) + "/prepare"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("COOKING"));
		mockMvc.perform(post("/api/orders/" + orderId + "/items/" + itemIds.get(1) + "/prepare"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("READY"));
		return orderId;
	}

	private long cookingTwoItemOrder() throws Exception {
		long orderId = createDraft();
		addItem(orderId, dishId(0), 1);
		addItem(orderId, dishId(1), 1);
		mockMvc.perform(post("/api/orders/" + orderId + "/place")).andExpect(status().isOk());
		mockMvc.perform(post("/api/orders/" + orderId + "/start")).andExpect(status().isOk());
		return orderId;
	}

	private long createDraft() throws Exception {
		MvcResult created = mockMvc.perform(post("/api/orders"))
				.andExpect(status().isCreated())
				.andReturn();
		Number id = JsonPath.read(created.getResponse().getContentAsString(), "$.id");
		createdOrders.add(id.longValue());
		return id.longValue();
	}

	private void addItem(long orderId, long dishId, int quantity) throws Exception {
		mockMvc.perform(post("/api/orders/" + orderId + "/items")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"dishId\":" + dishId + ",\"quantity\":" + quantity + "}"))
				.andExpect(status().isOk());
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

	private String orderStatus(long orderId) {
		return jdbc.queryForObject("SELECT status FROM customer_order WHERE id = ?", String.class, orderId);
	}

	private int outboxCount(long orderId) {
		Integer count = jdbc.queryForObject(
				"SELECT COUNT(*) FROM analytics_outbox WHERE order_id = ?", Integer.class, orderId);
		return count == null ? 0 : count;
	}

}
