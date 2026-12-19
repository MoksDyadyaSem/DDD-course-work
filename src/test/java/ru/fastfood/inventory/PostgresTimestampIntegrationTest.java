package ru.fastfood.inventory;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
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

import ru.fastfood.shared.port.RestaurantClock;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("postgres")
@EnabledIfEnvironmentVariable(named = "FASTFOOD_TEST_POSTGRES_URL", matches = ".+")
class PostgresTimestampIntegrationTest {

	@DynamicPropertySource
	static void postgresProperties(DynamicPropertyRegistry registry) {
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

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private RestaurantClock clock;

	private PurchasingInventoryFixture fixture;
	private long supplierId;
	private long productId;

	@BeforeEach
	void setUp() {
		fixture = new PurchasingInventoryFixture(jdbc, clock);
		supplierId = fixture.insertSupplier("ООО Тест", true);
		productId = fixture.insertProduct("PG-T", "Тестовый продукт", "KG", "1.000");
	}

	@AfterEach
	void tearDown() {
		fixture.cleanupCreatedRows();
	}

	@Test
	void postgresCreatedAtKeepsMoscowOffset() throws Exception {
		MvcResult created = mockMvc.perform(post("/api/supplies")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"supplierId\":" + supplierId + ",\"lines\":[{\"productId\":" + productId
						+ ",\"quantity\":1.0}]}"))
				.andExpect(status().isCreated())
				.andReturn();
		String createdAt = JsonPath.read(created.getResponse().getContentAsString(), "$.createdAt");
		assertTrue(createdAt.contains("+03:00"), createdAt);
	}
}
