package ru.fastfood.inventory;

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;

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

import ru.fastfood.shared.port.RestaurantClock;

@SpringBootTest
@AutoConfigureMockMvc
class InventoryApiIntegrationTest {

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private RestaurantClock clock;

	private PurchasingInventoryFixture fixture;
	private long supplierId;
	private long beefId;
	private long nearBatchId;
	private long farBatchId;

	@BeforeEach
	void setUp() {
		fixture = new PurchasingInventoryFixture(jdbc, clock);
		supplierId = fixture.insertSupplier("ООО Мясоторг", true);
		beefId = fixture.insertProduct("BEEF-T", "Говядина", "KG", "5.000");
		nearBatchId = fixture.insertBatch(beefId, "3.000", fixture.today().plusDays(2));
		farBatchId = fixture.insertBatch(beefId, "4.000", fixture.today().plusDays(10));
	}

	@AfterEach
	void tearDown() {
		fixture.cleanupCreatedRows();
	}

	@Test
	void consumeFiveFromThreeAndFourLeavesZeroAndTwo() throws Exception {
		mockMvc.perform(post("/api/inventory/consume")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"productId\":" + beefId + ",\"quantity\":5.0,\"reason\":\"Кухня\"}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.usableQuantity").value(2.0))
				.andExpect(jsonPath("$.batches[0].id").value((int) nearBatchId))
				.andExpect(jsonPath("$.batches[0].quantity").value(0.0))
				.andExpect(jsonPath("$.batches[1].id").value((int) farBatchId))
				.andExpect(jsonPath("$.batches[1].quantity").value(2.0));
	}

	@Test
	void consumeAboveAvailableLeavesBatchesUnchanged() throws Exception {
		mockMvc.perform(post("/api/inventory/consume")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"productId\":" + beefId + ",\"quantity\":8.0}"))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("INSUFFICIENT_STOCK"))
				.andExpect(jsonPath("$.details.available").value(7.0));

		assertQuantity(nearBatchId, "3.000");
		assertQuantity(farBatchId, "4.000");
	}

	@Test
	void expiredBatchIsNotConsumedAndTodayExpiryIsAllowed() throws Exception {
		fixture.cleanupCreatedRows();
		fixture.insertSupplier("ООО Мясоторг", true);
		beefId = fixture.insertProduct("BEEF-T", "Говядина", "KG", "5.000");
		long expiredId = fixture.insertBatch(beefId, "5.000", fixture.today().minusDays(1));
		long todayId = fixture.insertBatch(beefId, "2.000", fixture.today());

		mockMvc.perform(post("/api/inventory/consume")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"productId\":" + beefId + ",\"quantity\":2.0}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.usableQuantity").value(0.0));

		assertQuantity(expiredId, "5.000");
		assertQuantity(todayId, "0.000");

		mockMvc.perform(post("/api/inventory/consume")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"productId\":" + beefId + ",\"quantity\":1.0}"))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("INSUFFICIENT_STOCK"));
		assertQuantity(expiredId, "5.000");
	}

	@Test
	void stockMovementBeforeSavingCountRejectsOldSnapshot() throws Exception {
		MvcResult snapshot = mockMvc.perform(get("/api/inventory/" + beefId))
				.andExpect(status().isOk())
				.andReturn();
		Number version = JsonPath.read(snapshot.getResponse().getContentAsString(), "$.version");

		mockMvc.perform(post("/api/inventory/consume")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"productId\":" + beefId + ",\"quantity\":1.0}"))
				.andExpect(status().isOk());

		mockMvc.perform(post("/api/inventory/counts")
				.contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"productId":%d,"stockVersion":%d,"lines":[
						  {"batchId":%d,"countedQuantity":3.0},
						  {"batchId":%d,"countedQuantity":4.0}
						]}
						""".formatted(beefId, version.longValue(), nearBatchId, farBatchId)))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("STALE_INVENTORY_COUNT"));
		assertQuantity(nearBatchId, "2.000");
		assertQuantity(farBatchId, "4.000");
	}

	@Test
	void staleCountAdjustReturnsConflictAndKeepsStock() throws Exception {
		long version = fixture.stockVersion(beefId);
		MvcResult countResult = mockMvc.perform(post("/api/inventory/counts")
				.contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"productId":%d,"stockVersion":%d,"lines":[
						  {"batchId":%d,"countedQuantity":3.0},
						  {"batchId":%d,"countedQuantity":4.0}
						]}
						""".formatted(beefId, version, nearBatchId, farBatchId)))
				.andExpect(status().isCreated())
				.andReturn();
		Number countId = JsonPath.read(countResult.getResponse().getContentAsString(), "$.id");

		mockMvc.perform(post("/api/inventory/consume")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"productId\":" + beefId + ",\"quantity\":1.0}"))
				.andExpect(status().isOk());

		mockMvc.perform(post("/api/inventory/counts/" + countId.longValue() + "/adjust"))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("STALE_INVENTORY_COUNT"));

		assertQuantity(nearBatchId, "2.000");
		assertQuantity(farBatchId, "4.000");
	}

	@Test
	void needsShowsLowStockWithoutCreatingSupplyOrder() throws Exception {
		mockMvc.perform(post("/api/inventory/consume")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"productId\":" + beefId + ",\"quantity\":5.0}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.usableQuantity").value(2.0))
				.andExpect(jsonPath("$.critical").value(true));

		mockMvc.perform(get("/api/inventory/needs"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.items[?(@.productId == " + beefId + ")]", hasSize(1)))
				.andExpect(jsonPath("$.items[?(@.productId == " + beefId + ")].usableQuantity").value(2.0));

		org.junit.jupiter.api.Assertions.assertEquals(0, fixture.supplyOrdersForProduct(beefId));
	}

	@Test
	void writeOffMarksExpiredBatchOnceAndLeavesTodayExpiry() throws Exception {
		fixture.cleanupCreatedRows();
		fixture.insertSupplier("ООО Мясоторг", true);
		beefId = fixture.insertProduct("BEEF-T", "Говядина", "KG", "5.000");
		long expiredId = fixture.insertBatch(beefId, "3.000", fixture.today().minusDays(1));
		long todayId = fixture.insertBatch(beefId, "2.000", fixture.today());
		long versionBefore = fixture.stockVersion(beefId);

		mockMvc.perform(post("/api/inventory/writeoff"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.writtenOff[?(@.batchId == " + expiredId + ")]", hasSize(1)))
				.andExpect(jsonPath("$.writtenOff[?(@.batchId == " + todayId + ")]", hasSize(0)));

		org.junit.jupiter.api.Assertions.assertTrue(fixture.batchWrittenOff(expiredId));
		org.junit.jupiter.api.Assertions.assertFalse(fixture.batchWrittenOff(todayId));
		org.junit.jupiter.api.Assertions.assertEquals(versionBefore + 1, fixture.stockVersion(beefId));

		mockMvc.perform(post("/api/inventory/writeoff"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.writtenOff[?(@.batchId == " + expiredId + ")]", hasSize(0)));
		org.junit.jupiter.api.Assertions.assertEquals(versionBefore + 1, fixture.stockVersion(beefId));
	}

	@Test
	void countCreatesMissingStockItemWithoutAbortingTransaction() throws Exception {
		long productId = fixture.insertProductWithoutStockItem("NEW-T", "Новый продукт", "KG", "1.000");
		org.junit.jupiter.api.Assertions.assertFalse(fixture.stockItemExists(productId));

		mockMvc.perform(post("/api/inventory/counts")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"productId\":" + productId + ",\"stockVersion\":0,\"lines\":[]}"))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.productId").value((int) productId));

		org.junit.jupiter.api.Assertions.assertTrue(fixture.stockItemExists(productId));
	}

	@Test
	void countTimestampUsesMoscowOffset() throws Exception {
		long version = fixture.stockVersion(beefId);
		MvcResult countResult = mockMvc.perform(post("/api/inventory/counts")
				.contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"productId":%d,"stockVersion":%d,"lines":[
						  {"batchId":%d,"countedQuantity":3.0},
						  {"batchId":%d,"countedQuantity":4.0}
						]}
						""".formatted(beefId, version, nearBatchId, farBatchId)))
				.andExpect(status().isCreated())
				.andReturn();
		String countedAt = JsonPath.read(countResult.getResponse().getContentAsString(), "$.countedAt");
		org.junit.jupiter.api.Assertions.assertTrue(countedAt.contains("+03:00"), countedAt);
	}

	@Test
	void countRequiresSnapshotVersion() throws Exception {
		mockMvc.perform(post("/api/inventory/counts")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"productId\":" + beefId + ",\"lines\":[]}"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
		mockMvc.perform(post("/api/inventory/counts")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"productId\":" + beefId + ",\"stockVersion\":-1,\"lines\":[]}"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
		mockMvc.perform(post("/api/inventory/counts")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"productId\":" + beefId + ",\"stockVersion\":" + fixture.stockVersion(beefId)
						+ ",\"lines\":[null]}"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
	}

	@Test
	void writeOffAfterSnapshotRejectsCount() throws Exception {
		long expired = fixture.insertBatch(beefId, "1.000", fixture.today().minusDays(1));
		long version = fixture.stockVersion(beefId);
		mockMvc.perform(post("/api/inventory/writeoff")).andExpect(status().isOk());
		mockMvc.perform(post("/api/inventory/counts")
				.contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"productId":%d,"stockVersion":%d,"lines":[
						  {"batchId":%d,"countedQuantity":3},
						  {"batchId":%d,"countedQuantity":4},
						  {"batchId":%d,"countedQuantity":1}
						]}
						""".formatted(beefId, version, nearBatchId, farBatchId, expired)))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("STALE_INVENTORY_COUNT"));
		org.junit.jupiter.api.Assertions.assertTrue(fixture.batchWrittenOff(expired));
	}

	@Test
	void receiptAfterSnapshotRejectsCount() throws Exception {
		long version = fixture.stockVersion(beefId);
		MvcResult created = mockMvc.perform(post("/api/supplies")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"supplierId\":" + supplierId + ",\"lines\":[{\"productId\":" + beefId
						+ ",\"quantity\":1}]}"))
				.andExpect(status().isCreated()).andReturn();
		Number supplyId = JsonPath.read(created.getResponse().getContentAsString(), "$.id");
		mockMvc.perform(post("/api/supplies/" + supplyId + "/send")).andExpect(status().isOk());
		mockMvc.perform(post("/api/supplies/" + supplyId + "/respond")
				.contentType(MediaType.APPLICATION_JSON).content("{\"decision\":\"CONFIRMED\"}"))
				.andExpect(status().isOk());
		mockMvc.perform(post("/api/supplies/" + supplyId + "/dispatch")).andExpect(status().isOk());
		mockMvc.perform(post("/api/supplies/" + supplyId + "/arrive")).andExpect(status().isOk());
		MvcResult supply = mockMvc.perform(get("/api/supplies/" + supplyId)).andExpect(status().isOk()).andReturn();
		Number lineId = JsonPath.read(supply.getResponse().getContentAsString(), "$.delivery.lines[0].id");
		mockMvc.perform(post("/api/supplies/" + supplyId + "/check")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"passed\":true,\"lines\":[{\"lineId\":" + lineId + ",\"expiryDate\":\""
						+ fixture.today().plusDays(4) + "\"}]}"))
				.andExpect(status().isOk());
		mockMvc.perform(post("/api/supplies/" + supplyId + "/accept")).andExpect(status().isOk());
		mockMvc.perform(post("/api/inventory/counts")
				.contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"productId":%d,"stockVersion":%d,"lines":[
						  {"batchId":%d,"countedQuantity":3},
						  {"batchId":%d,"countedQuantity":4}
						]}
						""".formatted(beefId, version, nearBatchId, farBatchId)))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("STALE_INVENTORY_COUNT"));
		org.junit.jupiter.api.Assertions.assertEquals(3, fixture.batchCountForProduct(beefId));
	}

	@Test
	void freshSnapshotCanBeAdjustedAndRetried() throws Exception {
		long version = fixture.stockVersion(beefId);
		MvcResult count = mockMvc.perform(post("/api/inventory/counts")
				.contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"productId":%d,"stockVersion":%d,"lines":[
						  {"batchId":%d,"countedQuantity":2.5},
						  {"batchId":%d,"countedQuantity":4.0}
						]}
						""".formatted(beefId, version, nearBatchId, farBatchId)))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.stockVersion").value(version))
				.andReturn();
		Number countId = JsonPath.read(count.getResponse().getContentAsString(), "$.id");
		mockMvc.perform(post("/api/inventory/counts/" + countId + "/adjust"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.onHandQuantity").value(6.5));
		mockMvc.perform(post("/api/inventory/counts/" + countId + "/adjust"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.onHandQuantity").value(6.5));
		org.junit.jupiter.api.Assertions.assertEquals(version + 1, fixture.stockVersion(beefId));
	}

	@Test
	void snapshotStillRequiresEveryOpenBatch() throws Exception {
		mockMvc.perform(post("/api/inventory/counts")
				.contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"productId":%d,"stockVersion":%d,"lines":[
						  {"batchId":%d,"countedQuantity":3.0}
						]}
						""".formatted(beefId, fixture.stockVersion(beefId), nearBatchId)))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("COUNT_LINES_INCOMPLETE"));
	}

	private void assertQuantity(long batchId, String expected) {
		BigDecimal actual = fixture.batchQuantity(batchId);
		org.junit.jupiter.api.Assertions.assertEquals(0, actual.compareTo(new BigDecimal(expected)));
	}
}
