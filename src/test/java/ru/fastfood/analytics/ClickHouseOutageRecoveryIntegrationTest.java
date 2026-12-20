package ru.fastfood.analytics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.jayway.jsonpath.JsonPath;
import com.zaxxer.hikari.HikariDataSource;

import ru.fastfood.analytics.adapter.out.clickhouse.ClickHouseCompletedOrderFactStore;
import ru.fastfood.analytics.application.AnalyticsSyncHandler;
import ru.fastfood.analytics.adapter.in.scheduling.AnalyticsOutboxWorker;
import ru.fastfood.analytics.port.out.AnalyticsOutboxStore;
import ru.fastfood.analytics.port.out.CompletedOrderFactStore.Fact;
import ru.fastfood.config.ClickHouseAccess;
import ru.fastfood.shared.port.CompletedOrderSource;
import ru.fastfood.shared.port.RestaurantClock;

/**
 * Opt-in proof on real PostgreSQL and real ClickHouse.
 * ClickHouse loss is simulated at application level and does not stop the server.
 * Uses a random PostgreSQL schema and a random ClickHouse database.
 */
@SpringBootTest(properties = {
		"fastfood.clickhouse.enabled=true",
		"fastfood.analytics.poll-interval-ms=3600000"
})
@AutoConfigureMockMvc
@ActiveProfiles("postgres")
@EnabledIfEnvironmentVariable(named = "FASTFOOD_TEST_POSTGRES_URL", matches = ".+")
@EnabledIfEnvironmentVariable(named = "FASTFOOD_TEST_CLICKHOUSE_URL", matches = ".+")
@Import(ClickHouseOutageRecoveryIntegrationTest.IsolationConfiguration.class)
class ClickHouseOutageRecoveryIntegrationTest {

	private static IsolatedAnalyticsStores isolated;

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private RestaurantClock clock;

	@Autowired
	private SwitchableClickHouseFactStore clickHouse;

	@Autowired
	private ClickHouseAccess clickHouseAccess;

	@Autowired
	private AnalyticsOutboxStore outbox;

	@Autowired
	private AnalyticsSyncHandler sync;

	@Autowired
	private CompletedOrderSource completedOrderSource;

	@Autowired
	private PlatformTransactionManager transactionManager;

	@Autowired
	private AnalyticsOutboxWorker worker;

	@Autowired
	private ThreadPoolTaskScheduler taskScheduler;

	private final List<Long> createdOrders = new ArrayList<>();

	@DynamicPropertySource
	static void isolatedStores(DynamicPropertyRegistry registry) {
		isolated = IsolatedAnalyticsStores.fromEnvironment();
		isolated.create();
		registry.add("spring.datasource.url", isolated::isolatedPostgresJdbcUrl);
		registry.add("spring.datasource.hikari.schema", isolated::postgresSchema);
		registry.add("spring.datasource.username", () -> nullToEmpty(isolated.postgresUser()));
		registry.add("spring.datasource.password", () -> nullToEmpty(isolated.postgresPassword()));
		registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
		registry.add("spring.flyway.schemas", isolated::postgresSchema);
		registry.add("spring.flyway.default-schema", isolated::postgresSchema);
		registry.add("spring.flyway.create-schemas", () -> "true");
		registry.add("CLICKHOUSE_URL", isolated::isolatedClickHouseUrl);
		registry.add("fastfood.clickhouse.url", isolated::isolatedClickHouseUrl);
		registry.add("fastfood.clickhouse.enabled", () -> "true");
		String clickHouseUser = System.getenv("FASTFOOD_TEST_CLICKHOUSE_USER");
		String clickHousePassword = System.getenv("FASTFOOD_TEST_CLICKHOUSE_PASSWORD");
		if (clickHouseUser != null && !clickHouseUser.isBlank()) {
			registry.add("fastfood.clickhouse.username", () -> clickHouseUser);
		}
		if (clickHousePassword != null) {
			registry.add("fastfood.clickhouse.password", () -> clickHousePassword);
		}
	}

	@AfterAll
	static void dropIsolatedStores() {
		if (isolated != null) {
			isolated.dropQuietly();
			isolated = null;
		}
	}

	@BeforeEach
	void assertIsolationThenSimulateOutage() throws Exception {
		assertIsolatedStores();
		clickHouse.clearFailures();
		clickHouse.simulateOutage();
	}

	@AfterEach
	void removeTestOrders() throws Exception {
		clickHouse.clearFailures();
		outbox.finishReconciliation(outbox.reconciliationState());
		if (!createdOrders.isEmpty()) {
			String ids = createdOrders.stream().map(String::valueOf).collect(Collectors.joining(","));
			try (Connection connection = clickHouseAccess.openConnection();
					Statement statement = connection.createStatement()) {
				statement.execute("ALTER TABLE completed_order_fact DELETE WHERE order_id IN (" + ids
						+ ") SETTINGS mutations_sync = 1");
			}
		}
		for (long id : createdOrders) {
			jdbc.update("DELETE FROM analytics_outbox WHERE order_id = ?", id);
			jdbc.update("DELETE FROM customer_order_item WHERE customer_order_id = ?", id);
			jdbc.update("DELETE FROM customer_order WHERE id = ?", id);
		}
		createdOrders.clear();
	}

	@Test
	void completeSurvivesSimulatedClickHouseOutageAndRetryDeliversOnce() throws Exception {
		assertIsolatedStores();
		String day = clock.restaurantDate().toString();

		mockMvc.perform(get("/api/analytics/completed-orders").param("from", day).param("to", day))
				.andExpect(status().isServiceUnavailable())
				.andExpect(jsonPath("$.code").value("ANALYTICS_UNAVAILABLE"));

		long cancelledId = createDraft();
		addItem(cancelledId, dishId(0));
		mockMvc.perform(post("/api/orders/" + cancelledId + "/cancel"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("CANCELLED"));

		long orderId = createDraft();
		addItem(orderId, dishId(0));
		addItem(orderId, dishId(1));
		mockMvc.perform(post("/api/orders/" + orderId + "/place")).andExpect(status().isOk());
		mockMvc.perform(post("/api/orders/" + orderId + "/start")).andExpect(status().isOk());
		List<Integer> itemIds = itemIds(orderId);
		mockMvc.perform(post("/api/orders/" + orderId + "/items/" + itemIds.get(0) + "/prepare"))
				.andExpect(status().isOk());
		mockMvc.perform(post("/api/orders/" + orderId + "/items/" + itemIds.get(1) + "/prepare"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("READY"));

		MvcResult completed = mockMvc.perform(post("/api/orders/" + orderId + "/complete"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("COMPLETED"))
				.andReturn();
		BigDecimal total = new BigDecimal(JsonPath.read(completed.getResponse().getContentAsString(), "$.totalAmount")
				.toString()).setScale(2);

		assertEquals("COMPLETED", jdbc.queryForObject(
				"SELECT status FROM customer_order WHERE id = ?", String.class, orderId));
		assertEquals(1, outboxCount(orderId));
		assertEquals(0, outboxCount(cancelledId));

		mockMvc.perform(get("/api/analytics/completed-orders").param("from", day).param("to", day))
				.andExpect(status().isServiceUnavailable())
				.andExpect(jsonPath("$.code").value("ANALYTICS_UNAVAILABLE"));
		mockMvc.perform(get("/api/analytics/sync"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.clickhouseAvailable").value(false));

		assertIsolatedStores();
		clickHouse.restore();
		assertTrue(clickHouse.available());

		MvcResult baseline = mockMvc.perform(get("/api/analytics/completed-orders").param("from", day).param("to", day))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.source").value("ClickHouse"))
				.andReturn();
		int baselineCount = ((Number) JsonPath.read(baseline.getResponse().getContentAsString(), "$.completedOrderCount"))
				.intValue();
		BigDecimal baselineAmount = amount(baseline);

		mockMvc.perform(post("/api/analytics/sync/retry")).andExpect(status().isOk());

		MvcResult afterRetry = mockMvc.perform(get("/api/analytics/completed-orders").param("from", day).param("to", day))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.completedOrderCount").value(baselineCount + 1))
				.andReturn();
		assertEquals(baselineAmount.add(total), amount(afterRetry));
		assertEquals(1, clickHouseFactCount(orderId));
		assertEquals(0, clickHouseFactCount(cancelledId));

		mockMvc.perform(post("/api/analytics/sync/retry")).andExpect(status().isOk());
		mockMvc.perform(post("/api/orders/" + orderId + "/complete")).andExpect(status().isOk());
		mockMvc.perform(post("/api/analytics/sync/retry")).andExpect(status().isOk());

		MvcResult afterRepeat = mockMvc.perform(get("/api/analytics/completed-orders").param("from", day).param("to", day))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.completedOrderCount").value(baselineCount + 1))
				.andReturn();
		assertEquals(baselineAmount.add(total), amount(afterRepeat));
		assertEquals(1, clickHouseFactCount(orderId));
		assertEquals(1, outboxCount(orderId));
	}

	@Test
	void failedSentFactLookupIsVisibleAndScheduledRecoveryAvoidsExtraInsert() throws Exception {
		clickHouse.restore();
		long lost = insertCompletedOrder();
		long present = insertCompletedOrder();
		sync.retry();
		assertEquals(1, clickHouseFactCount(lost));
		assertEquals(1, clickHouseRawFactCount(present));

		try (Connection connection = clickHouseAccess.openConnection();
				Statement statement = connection.createStatement()) {
			statement.execute("ALTER TABLE completed_order_fact DELETE WHERE order_id = " + lost
					+ " SETTINGS mutations_sync = 1");
		}
		clickHouse.failLookups(true);
		mockMvc.perform(post("/api/analytics/sync/retry"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.clickhouseAvailable").value(true))
				.andExpect(jsonPath("$.failedCount").value(2))
				.andExpect(jsonPath("$.sentCount").value(0));
		assertEquals("VERIFY", outbox.findByOrderId(lost).orElseThrow().status());
		sync.reconcileScheduled();
		assertEquals(0, clickHouseFactCount(lost));
		assertEquals(1, clickHouseRawFactCount(present));

		clickHouse.failLookups(false);
		sync.reconcileScheduled();
		mockMvc.perform(get("/api/analytics/sync"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.failedCount").value(0))
				.andExpect(jsonPath("$.sentCount").value(2));
		assertEquals(1, clickHouseFactCount(lost));
		assertEquals(1, clickHouseRawFactCount(present));
		String day = clock.restaurantDate().toString();
		mockMvc.perform(get("/api/analytics/completed-orders").param("from", day).param("to", day))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.completedOrderCount").value(2))
				.andExpect(jsonPath("$.completedOrdersAmount").value(700.00));
	}

	@Test
	void processStopDuringReconciliationResumesOnRealDatabases() throws Exception {
		assertInterruptedScanRecovers(new AssertionError("simulated process stop"));
	}

	@Test
	void transientPostgresFailureDuringReconciliationResumesOnRealDatabases() throws Exception {
		assertInterruptedScanRecovers(new IllegalStateException("simulated PostgreSQL failure"));
	}

	@Test
	void interruptedClickHouseLookupResumesOnRealDatabases() throws Exception {
		clickHouse.restore();
		long first = insertCompletedOrder();
		long second = insertCompletedOrder();
		sync.retry();
		try (Connection connection = clickHouseAccess.openConnection();
				Statement statement = connection.createStatement()) {
			statement.execute("ALTER TABLE completed_order_fact DELETE WHERE order_id IN (" + first + "," + second
					+ ") SETTINGS mutations_sync = 1");
		}

		var interrupted = spy(clickHouse);
		doThrow(new AssertionError("simulated process stop")).when(interrupted).exists(second);
		var stopped = new AnalyticsSyncHandler(outbox, interrupted, completedOrderSource, clock, 5);
		assertThrows(AssertionError.class, stopped::retry);

		var restarted = new AnalyticsSyncHandler(outbox, clickHouse, completedOrderSource, clock, 5);
		restarted.reconcileScheduled();
		assertEquals(0, restarted.status().pendingCount());
		assertEquals(0, restarted.status().failedCount());
		assertEquals(2, restarted.status().sentCount());
		assertEquals(1, clickHouseRawFactCount(first));
		assertEquals(1, clickHouseRawFactCount(second));
	}

	private void assertInterruptedScanRecovers(Throwable failure) throws Exception {
		clickHouse.restore();
		long first = insertCompletedOrder();
		long second = insertCompletedOrder();
		sync.retry();
		try (Connection connection = clickHouseAccess.openConnection();
				Statement statement = connection.createStatement()) {
			statement.execute("ALTER TABLE completed_order_fact DELETE WHERE order_id IN (" + first + "," + second
					+ ") SETTINGS mutations_sync = 1");
		}

		AnalyticsOutboxStore faulty = mock(AnalyticsOutboxStore.class, delegatesTo(outbox));
		doThrow(failure).when(faulty).enqueueReconciliation(any(), eq(second), any(), any(), any(), any());
		var interrupted = new AnalyticsSyncHandler(faulty, clickHouse, completedOrderSource, clock, 5);
		assertThrows(failure.getClass(), interrupted::retry);

		var restarted = new AnalyticsSyncHandler(outbox, clickHouse, completedOrderSource, clock, 5);
		var unfinished = restarted.status();
		assertTrue(unfinished.reconciliationInProgress());
		assertTrue(unfinished.pendingCount() > 0);
		assertEquals(0, unfinished.sentCount());
		mockMvc.perform(get("/api/analytics/sync"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.reconciliationInProgress").value(true))
				.andExpect(jsonPath("$.pendingCount").value(2))
				.andExpect(jsonPath("$.sentCount").value(0));
		restarted.reconcileScheduled();
		assertEquals(0, restarted.status().pendingCount());
		assertEquals(0, restarted.status().failedCount());
		assertEquals(2, restarted.status().sentCount());
		assertEquals(1, clickHouseFactCount(first));
		assertEquals(1, clickHouseFactCount(second));
		assertEquals(1, clickHouseRawFactCount(first));
		assertEquals(1, clickHouseRawFactCount(second));
	}

	@Test
	void postgresRollbackCannotAdvanceTheReconciliationCursor() {
		clickHouse.restore();
		long orderId = insertCompletedOrder();
		sync.retry();
		outbox.startReconciliation(orderId);
		var before = outbox.reconciliationState();
		var fact = completedOrderSource.findCompletedAfter(0, orderId, 1).get(0);
		TransactionTemplate tx = new TransactionTemplate(transactionManager);

		assertThrows(IllegalStateException.class, () -> tx.executeWithoutResult(status -> {
			assertTrue(outbox.enqueueReconciliation(before, orderId, fact.completedAt(), clock.restaurantDate(),
					fact.totalAmount(), clock.now()));
			throw new IllegalStateException("simulated rollback");
		}));
		assertEquals(before, outbox.reconciliationState());
		assertEquals("SENT", outbox.findByOrderId(orderId).orElseThrow().status());
		assertEquals(0, outbox.counts().sentCount());
		assertTrue(outbox.counts().reconciliationInProgress());
		sync.reconcileScheduled();
	}

	@Test
	void lostAcknowledgementDoesNotRepeatAnExistingClickHouseInsert() throws Exception {
		clickHouse.restore();
		long orderId = insertCompletedOrder();
		var row = outbox.findByOrderId(orderId).orElseThrow();
		clickHouse.insert(new Fact(orderId, row.completedAt(), row.restaurantDate(), row.totalAmount(), clock.now()));
		assertEquals("NEW", row.status());

		sync.retry();

		assertEquals("SENT", outbox.findByOrderId(orderId).orElseThrow().status());
		assertEquals(1, clickHouseRawFactCount(orderId));
	}

	@Test
	void scheduledNewDeliveryProceedsWhileHistoricalLookupIsBlocked() throws Exception {
		clickHouse.restore();
		long historical = insertCompletedOrder();
		sync.retry();
		outbox.startReconciliation(historical);
		var entered = new CountDownLatch(1);
		var release = new CountDownLatch(1);
		clickHouse.pauseLookup(historical, entered, release);
		var reconciliation = taskScheduler.schedule(worker::pollReconciliation, Instant.now());
		try {
			assertTrue(entered.await(10, TimeUnit.SECONDS));
			long fresh = insertCompletedOrder();
			var delivery = taskScheduler.schedule(worker::poll, Instant.now());
			delivery.get(10, TimeUnit.SECONDS);
			assertEquals("SENT", outbox.findByOrderId(fresh).orElseThrow().status());
			assertEquals(1, clickHouseFactCount(fresh));
		}
		finally {
			release.countDown();
			reconciliation.get(10, TimeUnit.SECONDS);
		}
	}

	@Test
	void postgresQueueMovesPastPermanentlyFailingClickHouseFacts() {
		clickHouse.restore();
		List<Long> ids = new ArrayList<>();
		for (int i = 0; i < 51; i++) {
			long id = insertCompletedOrder();
			ids.add(id);
			if (i < 50) {
				clickHouse.failInsertFor(id);
			}
		}
		sync.deliverScheduled();
		sync.deliverScheduled();

		assertEquals("SENT", outbox.findByOrderId(ids.get(50)).orElseThrow().status());
		assertEquals(50, outbox.counts().failedCount());
		assertEquals(2, outbox.findByOrderId(ids.get(0)).orElseThrow().attempts());
	}

	private long insertCompletedOrder() {
		OffsetDateTime now = clock.now();
		KeyHolder keys = new GeneratedKeyHolder();
		jdbc.update(connection -> {
			PreparedStatement ps = connection.prepareStatement(
					"""
					INSERT INTO customer_order (status, total_amount, created_at, completed_at)
					VALUES ('COMPLETED', 350.00, ?, ?)
					""",
					new String[] { "id" });
			ps.setObject(1, now);
			ps.setObject(2, now);
			return ps;
		}, keys);
		long id = keys.getKey().longValue();
		createdOrders.add(id);
		outbox.insertNewIfAbsent(id, now, clock.restaurantDate(), new BigDecimal("350.00"), now);
		return id;
	}

	private void assertIsolatedStores() throws Exception {
		if (isolated == null
				|| !IsolatedAnalyticsStores.isSafeIsolatedName(isolated.postgresSchema())
				|| !IsolatedAnalyticsStores.isSafeIsolatedName(isolated.clickHouseDatabase())) {
			throw new IllegalStateException("Isolated store names are missing or unsafe");
		}
		String schema = jdbc.queryForObject("SELECT current_schema()", String.class);
		assertEquals(isolated.postgresSchema(), schema);
		String orderSchema = jdbc.queryForObject(
				"""
				SELECT n.nspname
				FROM pg_class c
				JOIN pg_namespace n ON n.oid = c.relnamespace
				WHERE c.relname = 'customer_order' AND n.nspname = ?
				""",
				String.class,
				isolated.postgresSchema());
		assertEquals(isolated.postgresSchema(), orderSchema);
		String flywaySchema = jdbc.queryForObject(
				"""
				SELECT n.nspname
				FROM pg_class c
				JOIN pg_namespace n ON n.oid = c.relnamespace
				WHERE c.relname = 'flyway_schema_history' AND n.nspname = ?
				""",
				String.class,
				isolated.postgresSchema());
		assertEquals(isolated.postgresSchema(), flywaySchema);

		try (Connection connection = clickHouseAccess.openConnection();
				Statement statement = connection.createStatement();
				ResultSet rs = statement.executeQuery("SELECT currentDatabase()")) {
			assertTrue(rs.next());
			assertEquals(isolated.clickHouseDatabase(), rs.getString(1));
		}
	}

	private long createDraft() throws Exception {
		MvcResult created = mockMvc.perform(post("/api/orders"))
				.andExpect(status().isCreated())
				.andReturn();
		long orderId = ((Number) JsonPath.read(created.getResponse().getContentAsString(), "$.id")).longValue();
		createdOrders.add(orderId);
		return orderId;
	}

	private void addItem(long orderId, long dishId) throws Exception {
		mockMvc.perform(post("/api/orders/" + orderId + "/items")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"dishId\":" + dishId + ",\"quantity\":1}"))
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

	private int outboxCount(long orderId) {
		Integer count = jdbc.queryForObject(
				"SELECT COUNT(*) FROM analytics_outbox WHERE order_id = ?", Integer.class, orderId);
		return count == null ? 0 : count;
	}

	private static BigDecimal amount(MvcResult result) throws Exception {
		return new BigDecimal(JsonPath.read(result.getResponse().getContentAsString(), "$.completedOrdersAmount")
				.toString()).setScale(2);
	}

	private int clickHouseFactCount(long orderId) throws Exception {
		try (Connection connection = clickHouseAccess.openConnection();
				var ps = connection.prepareStatement(
						"SELECT count() FROM completed_order_fact FINAL WHERE order_id = ?")) {
			ps.setLong(1, orderId);
			try (ResultSet rs = ps.executeQuery()) {
				rs.next();
				return ((Number) rs.getObject(1)).intValue();
			}
		}
	}

	private int clickHouseRawFactCount(long orderId) throws Exception {
		try (Connection connection = clickHouseAccess.openConnection();
				var ps = connection.prepareStatement(
						"SELECT count() FROM completed_order_fact WHERE order_id = ?")) {
			ps.setLong(1, orderId);
			try (ResultSet rs = ps.executeQuery()) {
				rs.next();
				return ((Number) rs.getObject(1)).intValue();
			}
		}
	}

	private static String nullToEmpty(String value) {
		return value == null ? "" : value;
	}

	static class IsolationConfiguration {

		@Bean
		@Primary
		DataSource isolatedDataSource() {
			if (isolated == null || !IsolatedAnalyticsStores.isSafeIsolatedName(isolated.postgresSchema())) {
				throw new IllegalStateException("Refusing to start without an isolated PostgreSQL schema");
			}
			HikariDataSource dataSource = new HikariDataSource();
			dataSource.setJdbcUrl(isolated.isolatedPostgresJdbcUrl());
			dataSource.setSchema(isolated.postgresSchema());
			dataSource.setUsername(nullToEmpty(isolated.postgresUser()));
			dataSource.setPassword(nullToEmpty(isolated.postgresPassword()));
			dataSource.setDriverClassName("org.postgresql.Driver");
			return dataSource;
		}

		@Bean
		@Primary
		SwitchableClickHouseFactStore switchableClickHouseFactStore(ClickHouseCompletedOrderFactStore real) {
			return new SwitchableClickHouseFactStore(real);
		}

	}

}
