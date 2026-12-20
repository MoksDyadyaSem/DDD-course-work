package ru.fastfood.inventory.application;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import ru.fastfood.inventory.domain.Quantities;
import ru.fastfood.inventory.port.out.ProductCatalogPort;
import ru.fastfood.inventory.port.out.StockStorePort;
import ru.fastfood.inventory.port.out.StockStorePort.StockItemRecord;
import ru.fastfood.shared.BusinessException;
import ru.fastfood.shared.port.RestaurantClock;
import ru.fastfood.shared.port.StockReceiptPort;

@Service
public class StockReceiptService implements StockReceiptPort {

	private final ProductCatalogPort products;
	private final StockStorePort stock;
	private final RestaurantClock clock;

	public StockReceiptService(ProductCatalogPort products, StockStorePort stock, RestaurantClock clock) {
		this.products = products;
		this.stock = stock;
		this.clock = clock;
	}

	@Override
	@Transactional
	public void receiveAcceptedDelivery(long deliveryId, List<ReceiptLine> lines) {
		if (lines == null || lines.isEmpty()) {
			return;
		}
		List<ReceiptLine> ordered = new ArrayList<>(lines);
		ordered.sort(Comparator.comparingLong(ReceiptLine::productId).thenComparingLong(ReceiptLine::deliveryLineId));
		LinkedHashSet<Long> productIds = new LinkedHashSet<>();
		for (ReceiptLine line : ordered) {
			productIds.add(line.productId());
		}
		for (Long productId : productIds) {
			products.findById(productId)
					.orElseThrow(() -> InventoryErrors.productNotFound(productId));
			stock.lockOrCreate(productId);
		}
		for (ReceiptLine line : ordered) {
			receiveLine(deliveryId, line);
		}
	}

	private void receiveLine(long deliveryId, ReceiptLine line) {
		if (line.expiryDate() == null) {
			throw new BusinessException(409, "CHECK_REQUIRED", "Для приёмки нужен срок годности");
		}
		if (!Quantities.isPositive(line.quantity())) {
			throw new BusinessException(400, "INVALID_QUANTITY", "Количество поступления должно быть больше нуля");
		}
		StockItemRecord item = stock.lockOrCreate(line.productId());
		if (stock.receiptExists(line.deliveryLineId())) {
			return;
		}
		BigDecimal quantity = Quantities.normalize(line.quantity());
		long batchId = stock.insertBatch(
				item.id(),
				line.productId(),
				quantity,
				line.expiryDate(),
				clock.now(),
				line.deliveryLineId());
		stock.insertReceipt(deliveryId, line.deliveryLineId(), batchId, quantity, clock.now());
		stock.incrementVersion(item.id());
	}
}
