package ru.fastfood.inventory.port.out;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

public interface CriticalNoticeStorePort {

	long insert(long productId, BigDecimal usableQuantity, BigDecimal threshold, OffsetDateTime raisedAt);

	Optional<NoticeRecord> findById(long noticeId);

	List<NoticeRecord> findOpen();

	Optional<NoticeRecord> findLatestOpen(long productId);

	void acknowledge(long noticeId);

	record NoticeRecord(
			long id,
			long productId,
			BigDecimal usableQuantity,
			BigDecimal threshold,
			OffsetDateTime raisedAt,
			boolean acknowledged) {
	}
}
