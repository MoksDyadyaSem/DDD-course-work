package ru.fastfood.purchasing.application;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

public final class SupplyViews {

	private SupplyViews() {
	}

	public record SupplierView(long id, String name, boolean active) {
	}

	public record SupplyLineView(long id, long productId, String productName, String unit, BigDecimal quantity) {
	}

	public record DeliveryLineView(
			long id,
			long productId,
			String productName,
			String unit,
			BigDecimal quantity,
			LocalDate expiryDate) {
	}

	public record DeliveryView(
			long id,
			String status,
			Boolean checkPassed,
			String checkNote,
			List<DeliveryLineView> lines) {
	}

	public record SupplyView(
			long id,
			long supplierId,
			String supplierName,
			String status,
			String sendKey,
			OffsetDateTime createdAt,
			OffsetDateTime sentAt,
			OffsetDateTime respondedAt,
			String responseComment,
			List<SupplyLineView> lines,
			DeliveryView delivery) {
	}
}
