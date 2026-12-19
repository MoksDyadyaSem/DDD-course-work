package ru.fastfood.shared.port;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public interface StockReceiptPort {

	void receiveAcceptedDelivery(long deliveryId, List<ReceiptLine> lines);

	record ReceiptLine(long deliveryLineId, long productId, BigDecimal quantity, LocalDate expiryDate) {
	}

}
