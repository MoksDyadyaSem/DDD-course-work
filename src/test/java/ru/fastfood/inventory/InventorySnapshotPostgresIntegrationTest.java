package ru.fastfood.inventory;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;

import ru.fastfood.inventory.adapter.out.jdbc.JdbcStockStore;
import ru.fastfood.shared.port.RestaurantClock;

@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "INVENTORY_POSTGRES_TESTS", matches = "true")
class InventorySnapshotPostgresIntegrationTest {

	@Autowired
	private MockMvc mockMvc;
	@Autowired
	private JdbcTemplate jdbc;
	@Autowired
	private RestaurantClock clock;
	@MockitoSpyBean
	private JdbcStockStore stock;

	private PurchasingInventoryFixture fixture;

	@BeforeEach
	void setUp() throws Exception {
		fixture = new PurchasingInventoryFixture(jdbc, clock);
		try (var connection = jdbc.getDataSource().getConnection()) {
			assertEquals("PostgreSQL", connection.getMetaData().getDatabaseProductName());
		}
	}

	@AfterEach
	void tearDown() {
		fixture.cleanupCreatedRows();
	}

	@Test
	void snapshotVersionAndBatchesComeFromSameDatabaseSnapshot() throws Exception {
		long productId = fixture.insertProduct("SNAPSHOT", "Продукт", "KG", "1.000");
		fixture.insertBatch(productId, "7.000", fixture.today().plusDays(2));
		long version = fixture.stockVersion(productId);
		CountDownLatch versionRead = new CountDownLatch(1);
		CountDownLatch movementCommitted = new CountDownLatch(1);
		AtomicBoolean first = new AtomicBoolean(true);
		doAnswer(invocation -> {
			Object result = invocation.callRealMethod();
			if (invocation.getArgument(0, Long.class) == productId && first.compareAndSet(true, false)) {
				versionRead.countDown();
				if (!movementCommitted.await(10, TimeUnit.SECONDS)) {
					throw new AssertionError("Stock movement did not complete");
				}
			}
			return result;
		}).when(stock).findByProductId(anyLong());

		try (var pool = Executors.newSingleThreadExecutor()) {
			var snapshot = pool.submit(() -> mockMvc.perform(get("/api/inventory/" + productId))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.version").value(version))
					.andExpect(jsonPath("$.batches[0].quantity").value(7))
					.andReturn());
			try {
				assertTrue(versionRead.await(10, TimeUnit.SECONDS));
				mockMvc.perform(post("/api/inventory/consume")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"productId\":" + productId + ",\"quantity\":1}"))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.onHandQuantity").value(6));
			}
			finally {
				movementCommitted.countDown();
			}
			snapshot.get(10, TimeUnit.SECONDS);
		}
	}

	@Test
	void countWaitsForMovementAndRejectsItsOldVersion() throws Exception {
		long productId = fixture.insertProduct("LOCK", "Продукт", "KG", "1.000");
		long batchId = fixture.insertBatch(productId, "7.000", fixture.today().plusDays(2));
		long version = fixture.stockVersion(productId);
		var movementLocked = new CountDownLatch(1);
		var countAttempted = new CountDownLatch(1);
		var releaseMovement = new CountDownLatch(1);
		var first = new AtomicBoolean(true);
		doAnswer(invocation -> {
			if (invocation.getArgument(0, Long.class) != productId) {
				return invocation.callRealMethod();
			}
			if (first.compareAndSet(true, false)) {
				Object result = invocation.callRealMethod();
				movementLocked.countDown();
				if (!releaseMovement.await(10, TimeUnit.SECONDS)) {
					throw new AssertionError("Movement was not released");
				}
				return result;
			}
			countAttempted.countDown();
			return invocation.callRealMethod();
		}).when(stock).lockOrCreate(anyLong());

		try (var pool = Executors.newFixedThreadPool(2)) {
			var movement = pool.submit(() -> mockMvc.perform(post("/api/inventory/consume")
					.contentType(MediaType.APPLICATION_JSON)
					.content("{\"productId\":" + productId + ",\"quantity\":1}"))
					.andExpect(status().isOk()).andReturn());
			try {
				assertTrue(movementLocked.await(10, TimeUnit.SECONDS));
				var count = pool.submit(() -> mockMvc.perform(post("/api/inventory/counts")
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{"productId":%d,"stockVersion":%d,
								 "lines":[{"batchId":%d,"countedQuantity":7}]}
								""".formatted(productId, version, batchId)))
						.andExpect(status().isConflict())
						.andExpect(jsonPath("$.code").value("STALE_INVENTORY_COUNT")).andReturn());
				assertTrue(countAttempted.await(10, TimeUnit.SECONDS));
				assertThrows(TimeoutException.class, () -> count.get(250, TimeUnit.MILLISECONDS));
				assertTrue(Boolean.TRUE.equals(jdbc.queryForObject("""
						SELECT EXISTS (
						  SELECT 1 FROM pg_stat_activity
						  WHERE datname = current_database() AND wait_event_type = 'Lock'
						    AND query LIKE 'SELECT id FROM product WHERE id = % FOR UPDATE'
						)
						""", Boolean.class)), "PostgreSQL did not report a product row lock wait");
				releaseMovement.countDown();
				movement.get(10, TimeUnit.SECONDS);
				count.get(10, TimeUnit.SECONDS);
				assertEquals(0, fixture.batchQuantity(batchId).compareTo(new java.math.BigDecimal("6.000")));
			}
			finally {
				releaseMovement.countDown();
			}
		}
	}
}
