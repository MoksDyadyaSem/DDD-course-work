package ru.fastfood.purchasing.port.out;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import ru.fastfood.purchasing.domain.DeliveryStatus;
import ru.fastfood.purchasing.domain.SupplyOrderStatus;

public interface SupplyOrderStorePort {

	long insertDraft(long supplierId, String placeholderSendKey, OffsetDateTime createdAt);

	void updateSendKey(long orderId, String sendKey);

	Optional<OrderRecord> lockById(long orderId);

	Optional<OrderRecord> findById(long orderId);

	List<OrderRecord> findAll(SupplyOrderStatus statusFilter);

	void replaceLines(long orderId, List<LineDraft> lines);

	List<OrderLineRecord> findLines(long orderId);

	void markSent(long orderId, OffsetDateTime sentAt);

	void markResponded(long orderId, SupplyOrderStatus status, String comment, OffsetDateTime respondedAt);

	long insertDelivery(long orderId, OffsetDateTime createdAt);

	void insertDeliveryLine(long deliveryId, long orderLineId, long productId, BigDecimal quantity);

	Optional<DeliveryRecord> lockDeliveryByOrderId(long orderId);

	Optional<DeliveryRecord> findDeliveryByOrderId(long orderId);

	List<DeliveryLineRecord> findDeliveryLines(long deliveryId);

	void updateDeliveryStatus(long deliveryId, DeliveryStatus status);

	void markDispatched(long deliveryId, OffsetDateTime at);

	void markArrived(long deliveryId, OffsetDateTime at);

	void markChecked(long deliveryId, boolean passed, String note, OffsetDateTime at);

	void updateDeliveryLineExpiry(long lineId, LocalDate expiryDate);

	void markAccepted(long deliveryId, OffsetDateTime at);

	void markRejected(long deliveryId, OffsetDateTime at);

	void markReturnRequested(long deliveryId, OffsetDateTime at);

	void markReturned(long deliveryId, OffsetDateTime at);

	void markCancelled(long deliveryId, OffsetDateTime at);

	record OrderRecord(
			long id,
			long supplierId,
			String supplierName,
			SupplyOrderStatus status,
			String sendKey,
			OffsetDateTime createdAt,
			OffsetDateTime sentAt,
			OffsetDateTime respondedAt,
			String responseComment) {
	}

	record LineDraft(long productId, BigDecimal quantity) {
	}

	record OrderLineRecord(long id, long productId, String productName, String unit, BigDecimal quantity) {
	}

	record DeliveryRecord(
			long id,
			long supplyOrderId,
			DeliveryStatus status,
			Boolean checkPassed,
			String checkNote) {
	}

	record DeliveryLineRecord(
			long id,
			long productId,
			String productName,
			String unit,
			BigDecimal quantity,
			LocalDate expiryDate) {
	}
}
