package ru.fastfood.inventory.port.out;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

public interface ProductCatalogPort {

	List<ProductRecord> findAllOrderedById();

	Optional<ProductRecord> findById(long id);

	record ProductRecord(long id, String sku, String name, String unit, BigDecimal criticalThreshold) {
	}
}
