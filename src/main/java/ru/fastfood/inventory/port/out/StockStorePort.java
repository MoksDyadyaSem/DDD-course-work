package ru.fastfood.inventory.port.out;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

public interface StockStorePort {

	Optional<StockItemRecord> lockByProductId(long productId);

	StockItemRecord lockOrCreate(long productId);

	Optional<StockItemRecord> findByProductId(long productId);

	List<StockItemRecord> findAllItems();

	List<BatchRecord> findBatches(long productId);

	List<BatchRecord> findOpenBatches(long productId);

	List<BatchRecord> findExpiredOpenBatches(LocalDate restaurantDate);

	List<BatchRecord> findExpiredOpenBatches(long productId, LocalDate restaurantDate);

	void updateBatchQuantity(long batchId, BigDecimal quantity);

	boolean markWrittenOffIfOpen(long batchId);

	void incrementVersion(long stockItemId);

	long insertBatch(long stockItemId, long productId, BigDecimal quantity, LocalDate expiryDate,
			OffsetDateTime receivedAt, Long sourceDeliveryLineId);

	boolean receiptExists(long deliveryLineId);

	void insertReceipt(long deliveryId, long deliveryLineId, long stockBatchId, BigDecimal quantity,
			OffsetDateTime receivedAt);

	record StockItemRecord(long id, long productId, long version) {
	}

	record BatchRecord(
			long id,
			long stockItemId,
			long productId,
			BigDecimal quantity,
			LocalDate expiryDate,
			OffsetDateTime receivedAt,
			Long sourceDeliveryLineId,
			boolean writtenOff) {
	}
}
