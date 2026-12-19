package ru.fastfood.demo;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import ru.fastfood.shared.port.RestaurantClock;

@Component
public class DemoDataSeeder implements ApplicationRunner {

	private static final Logger log = LoggerFactory.getLogger(DemoDataSeeder.class);
	private static final String MARKER = "demo-stock-batches";

	private final JdbcTemplate jdbc;
	private final TransactionTemplate transactionTemplate;
	private final RestaurantClock clock;

	public DemoDataSeeder(
			JdbcTemplate jdbc,
			PlatformTransactionManager transactionManager,
			RestaurantClock clock) {
		this.jdbc = jdbc;
		this.transactionTemplate = new TransactionTemplate(transactionManager);
		this.clock = clock;
	}

	@Override
	public void run(ApplicationArguments args) {
		try {
			transactionTemplate.executeWithoutResult(status -> seedOnce());
		}
		catch (DuplicateKeyException ex) {
			log.info("Demo batch seed already completed by another startup");
		}
	}

	private void seedOnce() {
		if (markerPresent()) {
			return;
		}

		Integer batchCount = jdbc.queryForObject("SELECT COUNT(*) FROM stock_batch", Integer.class);
		if (batchCount != null && batchCount > 0) {
			insertMarker();
			log.info("Demo batch seed skipped: warehouse already has batches");
			return;
		}

		LocalDate restaurantDate = clock.restaurantDate();
		Timestamp receivedAt = Timestamp.from(clock.now().toInstant());

		insertBatch("BEEF", new BigDecimal("3.000"), restaurantDate.plusDays(2), receivedAt);
		insertBatch("BEEF", new BigDecimal("4.000"), restaurantDate.plusDays(10), receivedAt);
		insertBatch("BUN", new BigDecimal("40.000"), restaurantDate.plusDays(5), receivedAt);
		insertBatch("CHEESE", new BigDecimal("3.000"), restaurantDate.plusDays(7), receivedAt);
		insertBatch("POTATO", new BigDecimal("12.000"), restaurantDate.plusDays(14), receivedAt);
		insertBatch("OIL", new BigDecimal("4.000"), restaurantDate.plusDays(30), receivedAt);

		insertMarker();
		log.info("Demo stock batches seeded for restaurant date {}", restaurantDate);
	}

	private boolean markerPresent() {
		Integer count = jdbc.queryForObject(
				"SELECT COUNT(*) FROM app_seed_marker WHERE name = ?",
				Integer.class,
				MARKER);
		return count != null && count > 0;
	}

	private void insertMarker() {
		try {
			jdbc.update(
					"INSERT INTO app_seed_marker (name, seeded_at) VALUES (?, ?)",
					MARKER,
					Timestamp.from(clock.now().toInstant()));
		}
		catch (DuplicateKeyException ex) {
			throw ex;
		}
	}

	private void insertBatch(String sku, BigDecimal quantity, LocalDate expiry, Timestamp receivedAt) {
		List<long[]> ids = jdbc.query(
				"""
				SELECT si.id, p.id
				FROM stock_item si
				JOIN product p ON p.id = si.product_id
				WHERE p.sku = ?
				""",
				(rs, rowNum) -> new long[] { rs.getLong(1), rs.getLong(2) },
				sku);
		if (ids.isEmpty()) {
			throw new IllegalStateException("Не найден stock_item для продукта " + sku);
		}
		long stockItemId = ids.get(0)[0];
		long productId = ids.get(0)[1];
		jdbc.update(
				"""
				INSERT INTO stock_batch (
				    stock_item_id, product_id, quantity, expiry_date, received_at,
				    source_delivery_line_id, written_off
				) VALUES (?, ?, ?, ?, ?, NULL, FALSE)
				""",
				stockItemId,
				productId,
				quantity,
				expiry,
				receivedAt);
	}

}
