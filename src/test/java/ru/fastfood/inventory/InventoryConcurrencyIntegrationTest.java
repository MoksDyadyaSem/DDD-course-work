package ru.fastfood.inventory;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.jayway.jsonpath.JsonPath;

import ru.fastfood.shared.port.RestaurantClock;

@SpringBootTest
@AutoConfigureMockMvc
class InventoryConcurrencyIntegrationTest {

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private RestaurantClock clock;

	private PurchasingInventoryFixture fixture;

	@BeforeEach
	void setUp() {
		fixture = new PurchasingInventoryFixture(jdbc, clock);
	}

	@AfterEach
	void tearDown() {
		fixture.cleanupCreatedRows();
	}

	@Test
	void concurrentWriteOffDoesNotDuplicateBatchOrBumpVersionTwice() throws Exception {
		fixture.insertSupplier("ООО Мясоторг", true);
		long productId = fixture.insertProduct("BEEF-T", "Говядина", "KG", "5.000");
		long expiredId = fixture.insertBatch(productId, "3.000", fixture.today().minusDays(1));
		long versionBefore = fixture.stockVersion(productId);

		List<MvcResult> results = runConcurrent(
				() -> mockMvc.perform(post("/api/inventory/writeoff")).andReturn(),
				() -> mockMvc.perform(post("/api/inventory/writeoff")).andReturn());

		int writtenOffHits = 0;
		for (MvcResult result : results) {
			assertEquals(200, result.getResponse().getStatus());
			List<Integer> batchIds = JsonPath.read(result.getResponse().getContentAsString(), "$.writtenOff[*].batchId");
			if (batchIds.contains((int) expiredId) || batchIds.contains(expiredId)) {
				writtenOffHits++;
			}
		}
		assertEquals(1, writtenOffHits);
		assertTrue(fixture.batchWrittenOff(expiredId));
		assertEquals(versionBefore + 1, fixture.stockVersion(productId));
	}

	@Test
	void concurrentFirstCountCreatesSingleStockItem() throws Exception {
		long productId = fixture.insertProductWithoutStockItem("NEW-T", "Новый продукт", "KG", "1.000");

		List<MvcResult> results = runConcurrent(
				() -> mockMvc.perform(post("/api/inventory/counts")
						.contentType(org.springframework.http.MediaType.APPLICATION_JSON)
						.content("{\"productId\":" + productId + ",\"stockVersion\":0,\"lines\":[]}"))
						.andReturn(),
				() -> mockMvc.perform(post("/api/inventory/counts")
						.contentType(org.springframework.http.MediaType.APPLICATION_JSON)
						.content("{\"productId\":" + productId + ",\"stockVersion\":0,\"lines\":[]}"))
						.andReturn());

		for (MvcResult result : results) {
			int status = result.getResponse().getStatus();
			assertTrue(status == 201 || status == 409, "unexpected status " + status);
			if (status == 409) {
				assertEquals("CONCURRENT_MODIFICATION",
						JsonPath.read(result.getResponse().getContentAsString(), "$.code"));
			}
		}
		assertTrue(fixture.stockItemExists(productId));
		Integer items = jdbc.queryForObject("SELECT COUNT(*) FROM stock_item WHERE product_id = ?", Integer.class,
				productId);
		assertEquals(1, items);
	}

	@Test
	void concurrentCountAndConsumeNeverRestoreConsumedStock() throws Exception {
		long productId = fixture.insertProduct("BEEF-T", "Говядина", "KG", "1.000");
		long batchId = fixture.insertBatch(productId, "7.000", fixture.today().plusDays(2));
		long version = fixture.stockVersion(productId);
		List<MvcResult> results = runConcurrent(
				() -> mockMvc.perform(post("/api/inventory/counts")
						.contentType(org.springframework.http.MediaType.APPLICATION_JSON)
						.content("""
								{"productId":%d,"stockVersion":%d,
								 "lines":[{"batchId":%d,"countedQuantity":7}]}
								""".formatted(productId, version, batchId))).andReturn(),
				() -> mockMvc.perform(post("/api/inventory/consume")
						.contentType(org.springframework.http.MediaType.APPLICATION_JSON)
						.content("{\"productId\":" + productId + ",\"quantity\":1}")).andReturn());
		MvcResult count = results.get(0);
		assertEquals(200, results.get(1).getResponse().getStatus());
		int status = count.getResponse().getStatus();
		assertTrue(status == 201 || status == 409, "unexpected status " + status);
		if (status == 201) {
			Number countId = JsonPath.read(count.getResponse().getContentAsString(), "$.id");
			MvcResult adjustment = mockMvc.perform(post("/api/inventory/counts/" + countId + "/adjust")).andReturn();
			assertEquals(409, adjustment.getResponse().getStatus());
			assertEquals("STALE_INVENTORY_COUNT", JsonPath.read(adjustment.getResponse().getContentAsString(), "$.code"));
		}
		else {
			assertEquals("STALE_INVENTORY_COUNT", JsonPath.read(count.getResponse().getContentAsString(), "$.code"));
		}
		assertEquals(0, fixture.batchQuantity(batchId).compareTo(new java.math.BigDecimal("6.000")));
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
			results.add(left.get(15, TimeUnit.SECONDS));
			results.add(right.get(15, TimeUnit.SECONDS));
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
