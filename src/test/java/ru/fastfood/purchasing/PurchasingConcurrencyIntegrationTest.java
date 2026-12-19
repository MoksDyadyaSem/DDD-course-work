package ru.fastfood.purchasing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.jayway.jsonpath.JsonPath;

import ru.fastfood.inventory.PurchasingInventoryFixture;
import ru.fastfood.shared.port.RestaurantClock;

@SpringBootTest
@AutoConfigureMockMvc
class PurchasingConcurrencyIntegrationTest {

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private RestaurantClock clock;

	private PurchasingInventoryFixture fixture;
	private long supplierId;
	private long beefId;
	private long bunId;

	@BeforeEach
	void setUp() {
		fixture = new PurchasingInventoryFixture(jdbc, clock);
		supplierId = fixture.insertSupplier("ООО Мясоторг", true);
		beefId = fixture.insertProduct("BEEF-T", "Говядина", "KG", "5.000");
		bunId = fixture.insertProduct("BUN-T", "Булочка", "PCS", "20.000");
		fixture.insertBatch(beefId, "3.000", fixture.today().plusDays(2));
		fixture.insertBatch(bunId, "10.000", fixture.today().plusDays(3));
	}

	@AfterEach
	void tearDown() {
		fixture.cleanupCreatedRows();
	}

	@Test
	void oppositeProductOrderAcceptsDoNotDeadlockOrDoubleStock() throws Exception {
		long first = createCheckedSupply(
				"[{\"productId\":" + beefId + ",\"quantity\":2.0},{\"productId\":" + bunId + ",\"quantity\":4.0}]");
		long second = createCheckedSupply(
				"[{\"productId\":" + bunId + ",\"quantity\":5.0},{\"productId\":" + beefId + ",\"quantity\":1.0}]");

		List<MvcResult> results = runConcurrent(
				() -> mockMvc.perform(post("/api/supplies/" + first + "/accept")).andReturn(),
				() -> mockMvc.perform(post("/api/supplies/" + second + "/accept")).andReturn());

		for (MvcResult result : results) {
			int status = result.getResponse().getStatus();
			assertTrue(status == 200 || status == 409, "unexpected status " + status);
			if (status == 409) {
				assertEquals("CONCURRENT_MODIFICATION",
						JsonPath.read(result.getResponse().getContentAsString(), "$.code"));
			}
		}

		if (deliveryStatus(first).equals("CHECKED")) {
			mockMvc.perform(post("/api/supplies/" + first + "/accept")).andExpect(status().isOk());
		}
		if (deliveryStatus(second).equals("CHECKED")) {
			mockMvc.perform(post("/api/supplies/" + second + "/accept")).andExpect(status().isOk());
		}

		mockMvc.perform(get("/api/inventory/" + beefId))
				.andExpect(status().isOk());
		mockMvc.perform(get("/api/inventory/" + bunId))
				.andExpect(status().isOk());

		assertEquals(0, fixture.batchQuantityAfterReceipts(beefId).compareTo(new java.math.BigDecimal("6.000")));
		assertEquals(0, fixture.batchQuantityAfterReceipts(bunId).compareTo(new java.math.BigDecimal("19.000")));
		assertEquals(3, fixture.batchCountForProduct(beefId));
		assertEquals(3, fixture.batchCountForProduct(bunId));
	}

	private String deliveryStatus(long supplyId) throws Exception {
		MvcResult supply = mockMvc.perform(get("/api/supplies/" + supplyId)).andExpect(status().isOk()).andReturn();
		return JsonPath.read(supply.getResponse().getContentAsString(), "$.delivery.status");
	}

	private long createCheckedSupply(String linesJson) throws Exception {
		MvcResult created = mockMvc.perform(post("/api/supplies")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"supplierId\":" + supplierId + ",\"lines\":" + linesJson + "}"))
				.andExpect(status().isCreated())
				.andReturn();
		Number id = JsonPath.read(created.getResponse().getContentAsString(), "$.id");
		long supplyId = id.longValue();
		mockMvc.perform(post("/api/supplies/" + supplyId + "/send")).andExpect(status().isOk());
		mockMvc.perform(post("/api/supplies/" + supplyId + "/respond")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"decision\":\"CONFIRMED\"}"))
				.andExpect(status().isOk());
		mockMvc.perform(post("/api/supplies/" + supplyId + "/dispatch")).andExpect(status().isOk());
		mockMvc.perform(post("/api/supplies/" + supplyId + "/arrive")).andExpect(status().isOk());

		MvcResult supply = mockMvc.perform(get("/api/supplies/" + supplyId)).andExpect(status().isOk()).andReturn();
		List<Integer> lineIds = JsonPath.read(supply.getResponse().getContentAsString(), "$.delivery.lines[*].id");
		String expiry = fixture.today().plusDays(8).toString();
		StringBuilder body = new StringBuilder("{\"passed\":true,\"note\":\"ok\",\"lines\":[");
		for (int i = 0; i < lineIds.size(); i++) {
			if (i > 0) {
				body.append(',');
			}
			body.append("{\"lineId\":").append(lineIds.get(i)).append(",\"expiryDate\":\"").append(expiry).append("\"}");
		}
		body.append("]}");
		mockMvc.perform(post("/api/supplies/" + supplyId + "/check")
				.contentType(MediaType.APPLICATION_JSON)
				.content(body.toString()))
				.andExpect(status().isOk());
		return supplyId;
	}

	private List<MvcResult> runConcurrent(ThrowingCall first, ThrowingCall second) throws Exception {
		ExecutorService pool = Executors.newFixedThreadPool(2);
		CountDownLatch start = new CountDownLatch(1);
		try {
			Future<MvcResult> left = pool.submit(() -> {
				start.await(5, TimeUnit.SECONDS);
				return first.call();
			});
			Future<MvcResult> right = pool.submit(() -> {
				start.await(5, TimeUnit.SECONDS);
				return second.call();
			});
			start.countDown();
			List<MvcResult> results = new ArrayList<>();
			results.add(left.get(20, TimeUnit.SECONDS));
			results.add(right.get(20, TimeUnit.SECONDS));
			return results;
		}
		finally {
			pool.shutdownNow();
		}
	}

	@FunctionalInterface
	private interface ThrowingCall {
		MvcResult call() throws Exception;
	}
}
