package ru.fastfood.purchasing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;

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
class PurchasingInventoryFixtureCleanupTest {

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
	private long supplyId;

	@BeforeEach
	void setUp() {
		fixture = new PurchasingInventoryFixture(jdbc, clock);
		supplierId = fixture.insertSupplier("ООО Мясоторг", true);
		beefId = fixture.insertProduct("BEEF-T", "Говядина", "KG", "5.000");
		bunId = fixture.insertProduct("BUN-T", "Булочка", "PCS", "20.000");
	}

	@AfterEach
	void tearDown() {
		fixture.cleanupCreatedRows();
	}

	@Test
	void cleanupRemovesAllDeliveryLinesOfMultiProductOrder() throws Exception {
		MvcResult created = mockMvc.perform(post("/api/supplies")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"supplierId\":" + supplierId + ",\"lines\":["
						+ "{\"productId\":" + beefId + ",\"quantity\":2.0},"
						+ "{\"productId\":" + bunId + ",\"quantity\":4.0}]}"))
				.andExpect(status().isCreated())
				.andReturn();
		supplyId = ((Number) JsonPath.read(created.getResponse().getContentAsString(), "$.id")).longValue();

		mockMvc.perform(post("/api/supplies/" + supplyId + "/send")).andExpect(status().isOk());
		mockMvc.perform(post("/api/supplies/" + supplyId + "/respond")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"decision\":\"CONFIRMED\"}"))
				.andExpect(status().isOk());
		mockMvc.perform(post("/api/supplies/" + supplyId + "/dispatch")).andExpect(status().isOk());
		mockMvc.perform(post("/api/supplies/" + supplyId + "/arrive")).andExpect(status().isOk());

		MvcResult supply = mockMvc.perform(get("/api/supplies/" + supplyId)).andExpect(status().isOk()).andReturn();
		List<Integer> lineIds = JsonPath.read(supply.getResponse().getContentAsString(), "$.delivery.lines[*].id");
		Number deliveryId = JsonPath.read(supply.getResponse().getContentAsString(), "$.delivery.id");
		String expiry = fixture.today().plusDays(8).toString();
		mockMvc.perform(post("/api/supplies/" + supplyId + "/check")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"passed\":true,\"note\":\"ok\",\"lines\":["
						+ "{\"lineId\":" + lineIds.get(0) + ",\"expiryDate\":\"" + expiry + "\"},"
						+ "{\"lineId\":" + lineIds.get(1) + ",\"expiryDate\":\"" + expiry + "\"}]}"))
				.andExpect(status().isOk());
		mockMvc.perform(post("/api/supplies/" + supplyId + "/accept")).andExpect(status().isOk());

		assertEquals(2, count("SELECT COUNT(*) FROM delivery_line WHERE delivery_id = ?", deliveryId.longValue()));
		assertEquals(2, count("SELECT COUNT(*) FROM stock_receipt WHERE delivery_id = ?", deliveryId.longValue()));

		fixture.cleanupCreatedRows();

		assertEquals(0, count("SELECT COUNT(*) FROM stock_receipt WHERE delivery_id = ?", deliveryId.longValue()));
		assertEquals(0, count("SELECT COUNT(*) FROM delivery_line WHERE delivery_id = ?", deliveryId.longValue()));
		assertEquals(0, count("SELECT COUNT(*) FROM delivery WHERE id = ?", deliveryId.longValue()));
		assertEquals(0, count("SELECT COUNT(*) FROM supply_order_line WHERE supply_order_id = ?", supplyId));
		assertEquals(0, count("SELECT COUNT(*) FROM supply_order WHERE id = ?", supplyId));
		assertEquals(0, count("SELECT COUNT(*) FROM product WHERE id = ?", beefId));
		assertEquals(0, count("SELECT COUNT(*) FROM product WHERE id = ?", bunId));
		assertEquals(0, count("SELECT COUNT(*) FROM supplier WHERE id = ?", supplierId));
	}

	private int count(String sql, long id) {
		Integer value = jdbc.queryForObject(sql, Integer.class, id);
		return value == null ? 0 : value;
	}
}
