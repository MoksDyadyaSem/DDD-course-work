package ru.fastfood.purchasing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.jayway.jsonpath.JsonPath;

import ru.fastfood.inventory.PurchasingInventoryFixture;
import ru.fastfood.inventory.application.StockReceiptService;
import ru.fastfood.shared.port.RestaurantClock;
import ru.fastfood.shared.port.StockReceiptPort;

@SpringBootTest
@AutoConfigureMockMvc
@Import(SupplyAcceptRollbackTest.FailingReceiptConfiguration.class)
class SupplyAcceptRollbackTest {

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private RestaurantClock clock;

	@Autowired
	private FailingAfterWriteStockReceiptPort failingPort;

	private PurchasingInventoryFixture fixture;
	private long supplierId;
	private long beefId;
	private long bunId;

	@BeforeEach
	void setUp() {
		failingPort.reset();
		fixture = new PurchasingInventoryFixture(jdbc, clock);
		supplierId = fixture.insertSupplier("ООО Мясоторг", true);
		beefId = fixture.insertProduct("BEEF-T", "Говядина", "KG", "5.000");
		bunId = fixture.insertProduct("BUN-T", "Булочка", "PCS", "20.000");
		fixture.insertBatch(beefId, "3.000", fixture.today().plusDays(2));
		fixture.insertBatch(bunId, "10.000", fixture.today().plusDays(3));
	}

	@AfterEach
	void tearDown() {
		failingPort.reset();
		fixture.cleanupCreatedRows();
	}

	@Test
	void receiptFailureRollsBackAcceptedStatusAndWarehouse() throws Exception {
		long supplyId = createCheckedTwoLineSupply();
		long deliveryId = fixture.deliveryId(supplyId);
		long beefVersion = fixture.stockVersion(beefId);
		long bunVersion = fixture.stockVersion(bunId);
		int beefBatches = fixture.batchCountForProduct(beefId);
		int bunBatches = fixture.batchCountForProduct(bunId);

		failingPort.failAfterPartialWrite();
		mockMvc.perform(post("/api/supplies/" + supplyId + "/accept"))
				.andExpect(status().isInternalServerError());

		assertEquals("CHECKED", fixture.deliveryStatus(supplyId));
		assertEquals(0, fixture.receiptCountForDelivery(deliveryId));
		assertEquals(0, fixture.receiptCountForProduct(beefId));
		assertEquals(0, fixture.receiptCountForProduct(bunId));
		assertEquals(beefBatches, fixture.batchCountForProduct(beefId));
		assertEquals(bunBatches, fixture.batchCountForProduct(bunId));
		assertEquals(beefVersion, fixture.stockVersion(beefId));
		assertEquals(bunVersion, fixture.stockVersion(bunId));
		assertEquals(0, fixture.batchQuantityAfterReceipts(beefId).compareTo(new BigDecimal("3.000")));
		assertEquals(0, fixture.batchQuantityAfterReceipts(bunId).compareTo(new BigDecimal("10.000")));
	}

	@Test
	void successfulAcceptWithoutFailurePostsStockOnce() throws Exception {
		long supplyId = createCheckedTwoLineSupply();
		long deliveryId = fixture.deliveryId(supplyId);

		mockMvc.perform(post("/api/supplies/" + supplyId + "/accept"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.delivery.status").value("ACCEPTED"));

		assertEquals("ACCEPTED", fixture.deliveryStatus(supplyId));
		assertEquals(2, fixture.receiptCountForDelivery(deliveryId));
		assertEquals(0, fixture.batchQuantityAfterReceipts(beefId).compareTo(new BigDecimal("5.000")));
		assertEquals(0, fixture.batchQuantityAfterReceipts(bunId).compareTo(new BigDecimal("14.000")));
	}

	private long createCheckedTwoLineSupply() throws Exception {
		MvcResult created = mockMvc.perform(post("/api/supplies")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"supplierId\":" + supplierId + ",\"lines\":["
						+ "{\"productId\":" + beefId + ",\"quantity\":2.0},"
						+ "{\"productId\":" + bunId + ",\"quantity\":4.0}]}"))
				.andExpect(status().isCreated())
				.andReturn();
		long supplyId = ((Number) JsonPath.read(created.getResponse().getContentAsString(), "$.id")).longValue();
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
		mockMvc.perform(post("/api/supplies/" + supplyId + "/check")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"passed\":true,\"note\":\"ok\",\"lines\":["
						+ "{\"lineId\":" + lineIds.get(0) + ",\"expiryDate\":\"" + expiry + "\"},"
						+ "{\"lineId\":" + lineIds.get(1) + ",\"expiryDate\":\"" + expiry + "\"}]}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.delivery.status").value("CHECKED"));
		return supplyId;
	}

	@TestConfiguration
	static class FailingReceiptConfiguration {

		@Bean
		@Primary
		FailingAfterWriteStockReceiptPort failingAfterWriteStockReceiptPort(StockReceiptService realReceiptService) {
			return new FailingAfterWriteStockReceiptPort(realReceiptService);
		}
	}

	static final class FailingAfterWriteStockReceiptPort implements StockReceiptPort {

		private final StockReceiptService realReceiptService;
		private volatile boolean failAfterPartialWrite;

		FailingAfterWriteStockReceiptPort(StockReceiptService realReceiptService) {
			this.realReceiptService = realReceiptService;
		}

		void failAfterPartialWrite() {
			this.failAfterPartialWrite = true;
		}

		void reset() {
			this.failAfterPartialWrite = false;
		}

		@Override
		public void receiveAcceptedDelivery(long deliveryId, List<ReceiptLine> lines) {
			if (!failAfterPartialWrite) {
				realReceiptService.receiveAcceptedDelivery(deliveryId, lines);
				return;
			}
			if (lines != null && !lines.isEmpty()) {
				realReceiptService.receiveAcceptedDelivery(deliveryId, List.of(lines.get(0)));
			}
			throw new IllegalStateException("controlled receipt failure after warehouse write");
		}
	}
}
