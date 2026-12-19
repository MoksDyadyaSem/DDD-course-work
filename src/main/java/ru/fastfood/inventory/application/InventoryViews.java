package ru.fastfood.inventory.application;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

public final class InventoryViews {

	private InventoryViews() {
	}

	public record ProductView(long id, String sku, String name, String unit, BigDecimal criticalThreshold) {
	}

	public record BatchView(
			long id,
			BigDecimal quantity,
			LocalDate expiryDate,
			boolean expired,
			boolean writtenOff,
			boolean usable) {
	}

	public record InventoryItemView(
			long productId,
			String sku,
			String name,
			String unit,
			long version,
			BigDecimal usableQuantity,
			BigDecimal onHandQuantity,
			BigDecimal criticalThreshold,
			boolean critical,
			List<BatchView> batches) {
	}

	public record NeedItemView(
			long productId,
			String name,
			String unit,
			BigDecimal usableQuantity,
			BigDecimal criticalThreshold,
			Long noticeId,
			OffsetDateTime raisedAt) {
	}

	public record NeedsView(List<NeedItemView> items) {
	}

	public record AckView(long noticeId, boolean acknowledged) {
	}

	public record WrittenOffBatchView(long batchId, long productId, BigDecimal quantity, LocalDate expiryDate) {
	}

	public record WriteOffView(LocalDate restaurantDate, List<WrittenOffBatchView> writtenOff) {
	}

	public record CountLineView(long batchId, BigDecimal countedQuantity) {
	}

	public record CountView(
			long id,
			long productId,
			long stockVersion,
			OffsetDateTime countedAt,
			boolean adjusted,
			List<CountLineView> lines) {
	}
}
