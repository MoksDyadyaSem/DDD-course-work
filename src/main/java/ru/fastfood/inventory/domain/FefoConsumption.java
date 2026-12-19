package ru.fastfood.inventory.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public final class FefoConsumption {

	private FefoConsumption() {
	}

	public record Batch(long id, BigDecimal quantity, LocalDate expiryDate, boolean writtenOff) {
	}

	public record Take(long batchId, BigDecimal taken, BigDecimal remaining) {
	}

	public record Plan(BigDecimal available, List<Take> takes, boolean sufficient) {
	}

	public static Plan plan(List<Batch> batches, BigDecimal requested, LocalDate restaurantDate) {
		BigDecimal available = Quantities.zero();
		List<Batch> usable = new ArrayList<>();
		for (Batch batch : batches) {
			if (ExpiryRules.usable(batch.writtenOff(), batch.quantity(), batch.expiryDate(), restaurantDate)) {
				usable.add(batch);
				available = available.add(batch.quantity());
			}
		}
		usable.sort(Comparator.comparing(Batch::expiryDate).thenComparingLong(Batch::id));
		if (available.compareTo(requested) < 0) {
			return new Plan(available, List.of(), false);
		}
		List<Take> takes = new ArrayList<>();
		BigDecimal remainingNeed = requested;
		for (Batch batch : usable) {
			if (remainingNeed.compareTo(BigDecimal.ZERO) <= 0) {
				break;
			}
			BigDecimal taken = Quantities.min(batch.quantity(), remainingNeed);
			takes.add(new Take(batch.id(), taken, batch.quantity().subtract(taken)));
			remainingNeed = remainingNeed.subtract(taken);
		}
		return new Plan(available, List.copyOf(takes), true);
	}
}
