package ru.fastfood.inventory;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.Test;

import ru.fastfood.inventory.domain.ExpiryRules;
import ru.fastfood.inventory.domain.FefoConsumption;

class FefoConsumptionTest {

	private static final LocalDate TODAY = LocalDate.of(2026, 12, 19);

	@Test
	void consumesNearestExpiryFirstAndLeavesRemainderOnLaterBatch() {
		FefoConsumption.Plan plan = FefoConsumption.plan(
				List.of(
						new FefoConsumption.Batch(2, new BigDecimal("4.000"), TODAY.plusDays(10), false),
						new FefoConsumption.Batch(1, new BigDecimal("3.000"), TODAY.plusDays(2), false)),
				new BigDecimal("5.000"),
				TODAY);
		assertTrue(plan.sufficient());
		assertEquals(new BigDecimal("7.000"), plan.available());
		assertEquals(2, plan.takes().size());
		assertEquals(1L, plan.takes().get(0).batchId());
		assertEquals(0, plan.takes().get(0).remaining().compareTo(BigDecimal.ZERO));
		assertEquals(2L, plan.takes().get(1).batchId());
		assertEquals(0, plan.takes().get(1).remaining().compareTo(new BigDecimal("2.000")));
	}

	@Test
	void refusesWhenRequestedExceedsUsableWithoutAllocating() {
		FefoConsumption.Plan plan = FefoConsumption.plan(
				List.of(
						new FefoConsumption.Batch(1, new BigDecimal("3.000"), TODAY.plusDays(2), false),
						new FefoConsumption.Batch(2, new BigDecimal("4.000"), TODAY.plusDays(10), false)),
				new BigDecimal("8.000"),
				TODAY);
		assertFalse(plan.sufficient());
		assertTrue(plan.takes().isEmpty());
		assertEquals(0, plan.available().compareTo(new BigDecimal("7.000")));
	}

	@Test
	void skipsExpiredBatchesAndKeepsTodayExpiryUsable() {
		assertTrue(ExpiryRules.usable(false, new BigDecimal("1.000"), TODAY, TODAY));
		assertFalse(ExpiryRules.usable(false, new BigDecimal("1.000"), TODAY.minusDays(1), TODAY));
		FefoConsumption.Plan plan = FefoConsumption.plan(
				List.of(
						new FefoConsumption.Batch(1, new BigDecimal("5.000"), TODAY.minusDays(1), false),
						new FefoConsumption.Batch(2, new BigDecimal("2.000"), TODAY, false)),
				new BigDecimal("2.000"),
				TODAY);
		assertTrue(plan.sufficient());
		assertEquals(1, plan.takes().size());
		assertEquals(2L, plan.takes().get(0).batchId());
	}
}
