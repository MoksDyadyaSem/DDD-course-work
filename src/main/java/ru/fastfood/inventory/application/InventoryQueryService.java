package ru.fastfood.inventory.application;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import ru.fastfood.inventory.application.InventoryViews.BatchView;
import ru.fastfood.inventory.application.InventoryViews.CountLineView;
import ru.fastfood.inventory.application.InventoryViews.CountView;
import ru.fastfood.inventory.application.InventoryViews.InventoryItemView;
import ru.fastfood.inventory.application.InventoryViews.NeedItemView;
import ru.fastfood.inventory.application.InventoryViews.NeedsView;
import ru.fastfood.inventory.application.InventoryViews.ProductView;
import ru.fastfood.inventory.domain.CriticalStockPolicy;
import ru.fastfood.inventory.domain.ExpiryRules;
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
public class InventoryQueryService {

	private final ProductCatalogPort products;
	private final StockStorePort stock;
	private final InventoryCountStorePort counts;
	private final CriticalNoticeStorePort notices;
	private final RestaurantClock clock;

	public InventoryQueryService(
			ProductCatalogPort products,
			StockStorePort stock,
			InventoryCountStorePort counts,
			CriticalNoticeStorePort notices,
			RestaurantClock clock) {
		this.products = products;
		this.stock = stock;
		this.counts = counts;
		this.notices = notices;
		this.clock = clock;
	}

	@Transactional(readOnly = true)
	public List<ProductView> listProducts() {
		return products.findAllOrderedById().stream().map(this::toProduct).toList();
	}

	@Transactional(readOnly = true)
	public ProductView getProduct(long id) {
		return products.findById(id).map(this::toProduct).orElseThrow(() -> productNotFound(id));
	}

	@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
	public List<InventoryItemView> listInventory() {
		List<InventoryItemView> items = new ArrayList<>();
		for (ProductRecord product : products.findAllOrderedById()) {
			items.add(toInventoryItem(product));
		}
		return items;
	}

	@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
	public InventoryItemView getInventory(long productId) {
		ProductRecord product = products.findById(productId).orElseThrow(() -> productNotFound(productId));
		return toInventoryItem(product);
	}

	@Transactional(readOnly = true)
	public NeedsView needs() {
		Map<Long, NeedItemView> byProduct = new LinkedHashMap<>();
		for (InventoryItemView item : listInventory()) {
			if (CriticalStockPolicy.belowThreshold(item.usableQuantity(), item.criticalThreshold())) {
				NoticeRecord notice = notices.findLatestOpen(item.productId()).orElse(null);
				byProduct.put(item.productId(), new NeedItemView(
						item.productId(),
						item.name(),
						item.unit(),
						item.usableQuantity(),
						item.criticalThreshold(),
						notice == null ? null : notice.id(),
						notice == null ? null : notice.raisedAt()));
			}
		}
		for (NoticeRecord notice : notices.findOpen()) {
			if (byProduct.containsKey(notice.productId())) {
				continue;
			}
			ProductRecord product = products.findById(notice.productId()).orElse(null);
			if (product == null) {
				continue;
			}
			InventoryItemView item = toInventoryItem(product);
			byProduct.put(product.id(), new NeedItemView(
					product.id(),
					product.name(),
					product.unit(),
					item.usableQuantity(),
					product.criticalThreshold(),
					notice.id(),
					notice.raisedAt()));
		}
		return new NeedsView(List.copyOf(byProduct.values()));
	}

	@Transactional(readOnly = true)
	public CountView getCount(long countId) {
		CountRecord count = counts.findById(countId)
				.orElseThrow(() -> new BusinessException(404, "NOT_FOUND", "Подсчёт не найден"));
		List<CountLineView> lines = counts.findLines(countId).stream()
				.map(line -> new CountLineView(line.batchId(), line.countedQuantity()))
				.toList();
		return new CountView(count.id(), count.productId(), count.stockVersion(), count.countedAt(), count.adjusted(),
				lines);
	}

	InventoryItemView toInventoryItem(ProductRecord product) {
		LocalDate today = clock.restaurantDate();
		StockItemRecord item = stock.findByProductId(product.id()).orElse(null);
		long version = item == null ? 0L : item.version();
		List<BatchRecord> batches = stock.findBatches(product.id());
		BigDecimal usable = Quantities.zero();
		BigDecimal onHand = Quantities.zero();
		List<BatchView> views = new ArrayList<>();
		for (BatchRecord batch : batches) {
			boolean expired = ExpiryRules.expired(batch.expiryDate(), today);
			boolean usableBatch = ExpiryRules.usable(batch.writtenOff(), batch.quantity(), batch.expiryDate(), today);
			if (!batch.writtenOff()) {
				onHand = onHand.add(batch.quantity());
			}
			if (usableBatch) {
				usable = usable.add(batch.quantity());
			}
			views.add(new BatchView(
					batch.id(),
					batch.quantity(),
					batch.expiryDate(),
					expired,
					batch.writtenOff(),
					usableBatch));
		}
		boolean critical = CriticalStockPolicy.belowThreshold(usable, product.criticalThreshold());
		return new InventoryItemView(
				product.id(),
				product.sku(),
				product.name(),
				product.unit(),
				version,
				usable,
				onHand,
				product.criticalThreshold(),
				critical,
				List.copyOf(views));
	}

	BigDecimal usableQuantity(long productId) {
		LocalDate today = clock.restaurantDate();
		BigDecimal usable = Quantities.zero();
		for (BatchRecord batch : stock.findBatches(productId)) {
			if (ExpiryRules.usable(batch.writtenOff(), batch.quantity(), batch.expiryDate(), today)) {
				usable = usable.add(batch.quantity());
			}
		}
		return usable;
	}

	private ProductView toProduct(ProductRecord product) {
		return new ProductView(product.id(), product.sku(), product.name(), product.unit(), product.criticalThreshold());
	}

	static BusinessException productNotFound(long productId) {
		return new BusinessException(404, "PRODUCT_NOT_FOUND", "Продукт не найден", Map.of("productId", productId));
	}
}
