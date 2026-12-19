package ru.fastfood.purchasing;

import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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
class PurchasingApiIntegrationTest {

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private RestaurantClock clock;

	private PurchasingInventoryFixture fixture;
	private long supplierId;
	private long beefId;

	@BeforeEach
	void setUp() {
		fixture = new PurchasingInventoryFixture(jdbc, clock);
		supplierId = fixture.insertSupplier("ООО Мясоторг", true);
		beefId = fixture.insertProduct("BEEF-T", "Говядина", "KG", "5.000");
		fixture.insertBatch(beefId, "3.000", fixture.today().plusDays(2));
		fixture.insertBatch(beefId, "4.000", fixture.today().plusDays(10));
	}

	@AfterEach
	void tearDown() {
		fixture.cleanupCreatedRows();
	}

	@Test
	void emptyDraftCannotBeSent() throws Exception {
		MvcResult created = mockMvc.perform(post("/api/supplies")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"supplierId\":" + supplierId + ",\"lines\":[]}"))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.status").value("DRAFT"))
				.andReturn();
		Number id = JsonPath.read(created.getResponse().getContentAsString(), "$.id");

		mockMvc.perform(post("/api/supplies/" + id.longValue() + "/send"))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("EMPTY_SUPPLY_ORDER"));

		mockMvc.perform(get("/api/supplies/" + id.longValue()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("DRAFT"))
				.andExpect(jsonPath("$.delivery").value(nullValue()));
	}

	@Test
	void supplierFailureDoesNotPersistSentAndKeepsSendKey() throws Exception {
		long supplyId = createBeefSupply();
		MvcResult before = mockMvc.perform(get("/api/supplies/" + supplyId))
				.andExpect(status().isOk())
				.andReturn();
		String sendKey = JsonPath.read(before.getResponse().getContentAsString(), "$.sendKey");

		mockMvc.perform(post("/api/supplies/" + supplyId + "/send")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"simulateFailure\":true}"))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("SEND_FAILED"));

		mockMvc.perform(get("/api/supplies/" + supplyId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("DRAFT"))
				.andExpect(jsonPath("$.sendKey").value(sendKey))
				.andExpect(jsonPath("$.delivery").value(nullValue()));

		mockMvc.perform(post("/api/supplies/" + supplyId + "/send")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"simulateFailure\":false}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("SENT"))
				.andExpect(jsonPath("$.sendKey").value(sendKey))
				.andExpect(jsonPath("$.delivery.status").value("EXPECTED"));
	}

	@Test
	void repeatedAcceptDoesNotDoubleStock() throws Exception {
		long supplyId = createBeefSupply();
		advanceToChecked(supplyId, true);
		mockMvc.perform(post("/api/supplies/" + supplyId + "/accept"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.delivery.status").value("ACCEPTED"));

		mockMvc.perform(get("/api/inventory/" + beefId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.usableQuantity").value(17.0));

		mockMvc.perform(post("/api/supplies/" + supplyId + "/accept"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.delivery.status").value("ACCEPTED"));

		mockMvc.perform(get("/api/inventory/" + beefId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.usableQuantity").value(17.0));
		org.junit.jupiter.api.Assertions.assertEquals(3, fixture.batchCountForProduct(beefId));
	}

	@Test
	void rejectedDeliveryDoesNotCreateBatch() throws Exception {
		long supplyId = createBeefSupply();
		advanceToChecked(supplyId, false);
		mockMvc.perform(post("/api/supplies/" + supplyId + "/reject"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.delivery.status").value("REJECTED"));
		mockMvc.perform(post("/api/supplies/" + supplyId + "/return-request"))
				.andExpect(status().isOk());
		mockMvc.perform(post("/api/supplies/" + supplyId + "/return"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.delivery.status").value("RETURNED"));

		mockMvc.perform(get("/api/inventory/" + beefId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.usableQuantity").value(7.0));
		org.junit.jupiter.api.Assertions.assertEquals(2, fixture.batchCountForProduct(beefId));
		org.junit.jupiter.api.Assertions.assertEquals(0,
				jdbc.queryForObject("SELECT COUNT(*) FROM stock_receipt WHERE delivery_id IN (SELECT d.id FROM delivery d JOIN supply_order o ON o.id = d.supply_order_id WHERE o.supplier_id = ?)",
						Integer.class, supplierId));
	}

	@Test
	void supplierRejectCancelsExpectedDeliveryWithoutStockChange() throws Exception {
		long supplyId = createBeefSupply();
		mockMvc.perform(post("/api/supplies/" + supplyId + "/send")).andExpect(status().isOk());
		mockMvc.perform(post("/api/supplies/" + supplyId + "/respond")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"decision\":\"REJECTED\",\"comment\":\"нет товара\"}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("REJECTED"))
				.andExpect(jsonPath("$.responseComment").value("нет товара"))
				.andExpect(jsonPath("$.delivery.status").value("CANCELLED"));

		mockMvc.perform(get("/api/supplies?status=REJECTED"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[?(@.id == " + supplyId + ")].responseComment")
						.value(org.hamcrest.Matchers.contains("нет товара")));
		mockMvc.perform(get("/api/inventory/" + beefId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.usableQuantity").value(7.0));
		org.junit.jupiter.api.Assertions.assertEquals(2, fixture.batchCountForProduct(beefId));
	}

	@Test
	void supplierResponseCommentIsAvailableAfterResponding() throws Exception {
		long supplyId = createBeefSupply();
		mockMvc.perform(post("/api/supplies/" + supplyId + "/send")).andExpect(status().isOk());
		mockMvc.perform(post("/api/supplies/" + supplyId + "/respond")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"decision\":\"CONFIRMED\",\"comment\":\"подтверждаем отгрузку\"}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.responseComment").value("подтверждаем отгрузку"));
		mockMvc.perform(get("/api/supplies/" + supplyId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.responseComment").value("подтверждаем отгрузку"));
		mockMvc.perform(get("/api/supplies"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[?(@.id == " + supplyId + ")].responseComment")
						.value(org.hamcrest.Matchers.contains("подтверждаем отгрузку")));
		org.junit.jupiter.api.Assertions.assertEquals("подтверждаем отгрузку",
				jdbc.queryForObject("SELECT response_comment FROM supply_order WHERE id = ?", String.class, supplyId));
		mockMvc.perform(post("/api/supplies/" + supplyId + "/respond")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"decision\":\"CONFIRMED\",\"comment\":\"изменённый текст\"}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.responseComment").value("подтверждаем отгрузку"));
		mockMvc.perform(post("/api/supplies/" + supplyId + "/respond")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"decision\":\"REJECTED\",\"comment\":\"отказ\"}"))
				.andExpect(status().isConflict());
		mockMvc.perform(post("/api/supplies/" + supplyId + "/dispatch"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.responseComment").value("подтверждаем отгрузку"));
	}

	@Test
	void supplierResponseCommentIsOptionalAndLengthIsValidated() throws Exception {
		long withoutComment = createBeefSupply();
		mockMvc.perform(post("/api/supplies/" + withoutComment + "/send")).andExpect(status().isOk());
		mockMvc.perform(post("/api/supplies/" + withoutComment + "/respond")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"decision\":\"CONFIRMED\"}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.responseComment").value(nullValue()));

		long supplyId = createBeefSupply();
		mockMvc.perform(post("/api/supplies/" + supplyId + "/send")).andExpect(status().isOk());
		mockMvc.perform(post("/api/supplies/" + supplyId + "/respond")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"decision\":\"REJECTED\",\"comment\":\"" + "а".repeat(501) + "\"}"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
		mockMvc.perform(get("/api/supplies/" + supplyId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("SENT"))
				.andExpect(jsonPath("$.delivery.status").value("EXPECTED"))
				.andExpect(jsonPath("$.responseComment").value(nullValue()));
		mockMvc.perform(post("/api/supplies/" + supplyId + "/respond")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"decision\":\"REJECTED\",\"comment\":\"" + "а".repeat(500) + "\"}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.responseComment").value("а".repeat(500)))
				.andExpect(jsonPath("$.delivery.status").value("CANCELLED"));
	}

	@Test
	void partialAcceptIsRejectedAndStockUnchanged() throws Exception {
		long supplyId = createBeefSupply();
		advanceToChecked(supplyId, true);
		mockMvc.perform(post("/api/supplies/" + supplyId + "/accept")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"lineIds\":[1]}"))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("ACCEPTANCE_NOT_WHOLE"));

		mockMvc.perform(get("/api/supplies/" + supplyId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.delivery.status").value("CHECKED"));
		mockMvc.perform(get("/api/inventory/" + beefId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.usableQuantity").value(7.0));
	}

	@Test
	void positiveCheckWithoutExpiryShowsRussianMessage() throws Exception {
		long supplyId = createBeefSupply();
		mockMvc.perform(post("/api/supplies/" + supplyId + "/send")).andExpect(status().isOk());
		mockMvc.perform(post("/api/supplies/" + supplyId + "/respond")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"decision\":\"CONFIRMED\"}"))
				.andExpect(status().isOk());
		mockMvc.perform(post("/api/supplies/" + supplyId + "/dispatch")).andExpect(status().isOk());
		mockMvc.perform(post("/api/supplies/" + supplyId + "/arrive")).andExpect(status().isOk());

		MvcResult supply = mockMvc.perform(get("/api/supplies/" + supplyId)).andExpect(status().isOk()).andReturn();
		Number lineId = JsonPath.read(supply.getResponse().getContentAsString(), "$.delivery.lines[0].id");
		mockMvc.perform(post("/api/supplies/" + supplyId + "/check")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"passed\":true,\"note\":\"ok\",\"lines\":[{\"lineId\":" + lineId.longValue() + "}]}"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
				.andExpect(jsonPath("$.message").value("Укажите срок годности для каждой позиции поставки"));
	}

	@Test
	void incompleteCheckIsRejected() throws Exception {
		long supplyId = createBeefSupply();
		mockMvc.perform(post("/api/supplies/" + supplyId + "/send")).andExpect(status().isOk());
		mockMvc.perform(post("/api/supplies/" + supplyId + "/respond")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"decision\":\"CONFIRMED\"}"))
				.andExpect(status().isOk());
		mockMvc.perform(post("/api/supplies/" + supplyId + "/dispatch")).andExpect(status().isOk());
		mockMvc.perform(post("/api/supplies/" + supplyId + "/arrive")).andExpect(status().isOk());

		mockMvc.perform(post("/api/supplies/" + supplyId + "/check")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"passed\":true,\"note\":\"ok\",\"lines\":[]}"))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("CHECK_LINES_INCOMPLETE"));
	}

	@Test
	void createdAtUsesMoscowOffset() throws Exception {
		MvcResult created = mockMvc.perform(post("/api/supplies")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"supplierId\":" + supplierId + ",\"lines\":[{\"productId\":" + beefId
						+ ",\"quantity\":1.0}]}"))
				.andExpect(status().isCreated())
				.andReturn();
		String createdAt = JsonPath.read(created.getResponse().getContentAsString(), "$.createdAt");
		org.junit.jupiter.api.Assertions.assertTrue(createdAt.contains("+03:00"), createdAt);
	}

	private long createBeefSupply() throws Exception {
		MvcResult created = mockMvc.perform(post("/api/supplies")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"supplierId\":" + supplierId + ",\"lines\":[{\"productId\":" + beefId
						+ ",\"quantity\":10.0}]}"))
				.andExpect(status().isCreated())
				.andReturn();
		Number id = JsonPath.read(created.getResponse().getContentAsString(), "$.id");
		return id.longValue();
	}

	private void advanceToChecked(long supplyId, boolean passed) throws Exception {
		mockMvc.perform(post("/api/supplies/" + supplyId + "/send")).andExpect(status().isOk());
		mockMvc.perform(post("/api/supplies/" + supplyId + "/respond")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"decision\":\"CONFIRMED\"}"))
				.andExpect(status().isOk());
		mockMvc.perform(post("/api/supplies/" + supplyId + "/dispatch")).andExpect(status().isOk());
		mockMvc.perform(post("/api/supplies/" + supplyId + "/arrive")).andExpect(status().isOk());

		MvcResult supply = mockMvc.perform(get("/api/supplies/" + supplyId)).andExpect(status().isOk()).andReturn();
		Number lineId = JsonPath.read(supply.getResponse().getContentAsString(), "$.delivery.lines[0].id");
		String expiry = fixture.today().plusDays(8).toString();
		String body = passed
				? "{\"passed\":true,\"note\":\"ok\",\"lines\":[{\"lineId\":" + lineId.longValue()
						+ ",\"expiryDate\":\"" + expiry + "\"}]}"
				: "{\"passed\":false,\"note\":\"брак\",\"lines\":[{\"lineId\":" + lineId.longValue() + "}]}";
		mockMvc.perform(post("/api/supplies/" + supplyId + "/check")
				.contentType(MediaType.APPLICATION_JSON)
				.content(body))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.delivery.status").value("CHECKED"));
	}
}
