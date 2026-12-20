package ru.fastfood.inventory.port.out;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

public interface InventoryCountStorePort {

	long insertCount(long stockItemId, long productId, long stockVersion, OffsetDateTime countedAt);

	void insertLine(long countId, long batchId, BigDecimal countedQuantity);

	Optional<CountRecord> findById(long countId);

	List<CountLineRecord> findLines(long countId);

	void markAdjusted(long countId);

	record CountRecord(long id, long stockItemId, long productId, long stockVersion, OffsetDateTime countedAt,
			boolean adjusted) {
	}

	record CountLineRecord(long batchId, BigDecimal countedQuantity) {
	}
}
