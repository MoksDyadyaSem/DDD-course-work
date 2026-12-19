package ru.fastfood.inventory.application;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import ru.fastfood.inventory.application.InventoryViews.AckView;
import ru.fastfood.inventory.application.InventoryViews.CountLineView;
import ru.fastfood.inventory.application.InventoryViews.CountView;
import ru.fastfood.inventory.application.InventoryViews.InventoryItemView;
import ru.fastfood.inventory.application.InventoryViews.WriteOffView;
import ru.fastfood.inventory.application.InventoryViews.WrittenOffBatchView;
import ru.fastfood.inventory.domain.CriticalStockPolicy;
import ru.fastfood.inventory.domain.FefoConsumption;
import ru.fastfood.inventory.domain.Quantities;
import ru.fastfood.inventory.port.CriticalNoticeStorePort;
import ru.fastfood.inventory.port.CriticalNoticeStorePort.NoticeRecord;
import ru.fastfood.inventory.port.InventoryCountStorePort;
import ru.fastfood.inventory.port.InventoryCountStorePort.CountLineRecord;
import ru.fastfood.inventory.port.InventoryCountStorePort.CountRecord;
import ru.fastfood.inventory.port.ProductCatalogPort;
import ru.fastfood.inventory.port.ProductCatalogPort.ProductRecord;
import ru.fastfood.inventory.port.StockStorePort;
import ru.fastfood.inventory.port.StockStorePort.BatchRecord;
import ru.fastfood.inventory.port.StockStorePort.StockItemRecord;
import ru.fastfood.shared.BusinessException;
import ru.fastfood.shared.port.RestaurantClock;

@Service
public class InventoryCommandService {

	private final ProductCatalogPort products;
	private final StockStorePort stock;
	private final InventoryCountStorePort counts;
	private final CriticalNoticeStorePort notices;
	private final InventoryQueryService queries;
	private final RestaurantClock clock;

	public InventoryCommandService(
			ProductCatalogPort products,
			StockStorePort stock,
			InventoryCountStorePort counts,
			CriticalNoticeStorePort notices,
			InventoryQueryService queries,
			RestaurantClock clock) {
		this.products = products;
		this.stock = stock;
		this.counts = counts;
		this.notices = notices;
		this.queries = queries;
		this.clock = clock;
	}

	@Transactional
	public InventoryItemView consume(Long productId, BigDecimal quantity) {
		if (productId == null) {
			throw validation("Укажите продукт");
		}
		BigDecimal requested = requirePositiveQuantity(quantity);
		ProductRecord product = products.findById(productId)
				.orElseThrow(() -> InventoryQueryService.productNotFound(productId));
		StockItemRecord item = stock.lockOrCreate(productId);
		BigDecimal usableBefore = queries.usableQuantity(productId);
		List<FefoConsumption.Batch> batches = stock.findBatches(productId).stream()
				.map(batch -> new FefoConsumption.Batch(batch.id(), batch.quantity(), batch.expiryDate(),
						batch.writtenOff()))
				.toList();
		FefoConsumption.Plan plan = FefoConsumption.plan(batches, requested, clock.restaurantDate());
		if (!plan.sufficient()) {
			throw new BusinessException(409, "INSUFFICIENT_STOCK", "Недостаточно пригодного запаса", Map.of(
					"productId", productId,
					"requested", requested,
					"available", plan.available()));
		}
		for (FefoConsumption.Take take : plan.takes()) {
			stock.updateBatchQuantity(take.batchId(), take.remaining());
		}
		stock.incrementVersion(item.id());
		BigDecimal usableAfter = queries.usableQuantity(productId);
		raiseNoticeIfCrossed(product, usableBefore, usableAfter);
		return queries.getInventory(productId);
	}

	@Transactional
	public WriteOffView writeOffExpired() {
		TreeSet<Long> productIds = new TreeSet<>();
		for (BatchRecord batch : stock.findExpiredOpenBatches(clock.restaurantDate())) {
			productIds.add(batch.productId());
		}
		for (Long productId : productIds) {
			stock.lockOrCreate(productId);
		}
		List<WrittenOffBatchView> writtenOff = new ArrayList<>();
		for (Long productId : productIds) {
			ProductRecord product = products.findById(productId)
					.orElseThrow(() -> InventoryQueryService.productNotFound(productId));
			StockItemRecord item = stock.lockOrCreate(productId);
			BigDecimal usableBefore = queries.usableQuantity(productId);
			boolean changed = false;
			for (BatchRecord batch : stock.findExpiredOpenBatches(productId, clock.restaurantDate())) {
				if (stock.markWrittenOffIfOpen(batch.id())) {
					changed = true;
					writtenOff.add(new WrittenOffBatchView(batch.id(), batch.productId(), batch.quantity(),
							batch.expiryDate()));
				}
			}
			if (changed) {
				stock.incrementVersion(item.id());
				BigDecimal usableAfter = queries.usableQuantity(productId);
				raiseNoticeIfCrossed(product, usableBefore, usableAfter);
			}
		}
		return new WriteOffView(clock.restaurantDate(), List.copyOf(writtenOff));
	}

	@Transactional
	public CountView count(Long productId, Long stockVersion, List<CountLineInput> lines) {
		if (productId == null) {
			throw validation("Укажите продукт");
		}
		if (stockVersion == null || stockVersion < 0) {
			throw validation("Укажите версию снимка запаса для подсчёта");
		}
		if (lines == null) {
			throw validation("Укажите строки подсчёта");
		}
		products.findById(productId).orElseThrow(() -> InventoryQueryService.productNotFound(productId));
		StockItemRecord item = stock.lockOrCreate(productId);
		if (item.version() != stockVersion) {
			throw new BusinessException(409, "STALE_INVENTORY_COUNT",
					"Запас изменился после получения снимка. Обновите данные и повторите подсчёт.", Map.of(
							"countedVersion", stockVersion,
							"currentVersion", item.version()));
		}
		List<BatchRecord> openBatches = stock.findOpenBatches(productId);
		Set<Long> expected = new HashSet<>();
		for (BatchRecord batch : openBatches) {
			expected.add(batch.id());
		}
		Set<Long> seen = new HashSet<>();
		for (CountLineInput line : lines) {
			if (line == null || line.batchId() == null || line.countedQuantity() == null) {
				throw validation("Строка подсчёта неполная");
			}
			if (!Quantities.isNonNegative(line.countedQuantity()) || Quantities.exceedsScale(line.countedQuantity())) {
				throw new BusinessException(400, "INVALID_QUANTITY", "Количество подсчёта должно быть >= 0");
			}
			if (!seen.add(line.batchId()) || !expected.contains(line.batchId())) {
				throw new BusinessException(409, "COUNT_LINES_INCOMPLETE", "Подсчёт должен включать все несписанные партии");
			}
		}
		if (!seen.equals(expected)) {
			throw new BusinessException(409, "COUNT_LINES_INCOMPLETE", "Подсчёт должен включать все несписанные партии");
		}
		long countId = counts.insertCount(item.id(), productId, item.version(), clock.now());
		for (CountLineInput line : lines) {
			counts.insertLine(countId, line.batchId(), Quantities.normalize(line.countedQuantity()));
		}
		return queries.getCount(countId);
	}

	@Transactional
	public InventoryItemView adjust(long countId) {
		CountRecord count = counts.findById(countId)
				.orElseThrow(() -> new BusinessException(404, "NOT_FOUND", "Подсчёт не найден"));
		ProductRecord product = products.findById(count.productId())
				.orElseThrow(() -> InventoryQueryService.productNotFound(count.productId()));
		StockItemRecord item = stock.lockOrCreate(count.productId());
		CountRecord locked = counts.findById(countId)
				.orElseThrow(() -> new BusinessException(404, "NOT_FOUND", "Подсчёт не найден"));
		if (locked.adjusted()) {
			return queries.getInventory(locked.productId());
		}
		if (item.version() != locked.stockVersion()) {
			throw new BusinessException(409, "STALE_INVENTORY_COUNT", "Запас изменился после подсчёта", Map.of(
					"countId", countId,
					"countedVersion", locked.stockVersion(),
					"currentVersion", item.version()));
		}
		BigDecimal usableBefore = queries.usableQuantity(locked.productId());
		for (CountLineRecord line : counts.findLines(countId)) {
			stock.updateBatchQuantity(line.batchId(), line.countedQuantity());
		}
		stock.incrementVersion(item.id());
		counts.markAdjusted(countId);
		BigDecimal usableAfter = queries.usableQuantity(locked.productId());
		raiseNoticeIfCrossed(product, usableBefore, usableAfter);
		return queries.getInventory(locked.productId());
	}

	@Transactional
	public AckView acknowledge(long noticeId) {
		NoticeRecord notice = notices.findById(noticeId)
				.orElseThrow(() -> new BusinessException(404, "NOT_FOUND", "Сигнал критического запаса не найден"));
		if (!notice.acknowledged()) {
			notices.acknowledge(noticeId);
		}
		return new AckView(noticeId, true);
	}

	private void raiseNoticeIfCrossed(ProductRecord product, BigDecimal usableBefore, BigDecimal usableAfter) {
		if (CriticalStockPolicy.crossedBelow(usableBefore, usableAfter, product.criticalThreshold())) {
			notices.insert(product.id(), usableAfter, product.criticalThreshold(), clock.now());
		}
	}

	static BigDecimal requirePositiveQuantity(BigDecimal quantity) {
		if (quantity == null || !Quantities.isPositive(quantity) || Quantities.exceedsScale(quantity)) {
			throw new BusinessException(400, "INVALID_QUANTITY", "Количество должно быть больше нуля");
		}
		return Quantities.normalize(quantity);
	}

	private static BusinessException validation(String message) {
		return new BusinessException(400, "VALIDATION_ERROR", message);
	}

	public record CountLineInput(Long batchId, BigDecimal countedQuantity) {
	}
}
