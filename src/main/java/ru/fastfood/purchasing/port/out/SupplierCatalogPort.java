package ru.fastfood.purchasing.port.out;

import java.util.List;
import java.util.Optional;

public interface SupplierCatalogPort {

	List<SupplierRecord> findActiveOrderedById();

	Optional<SupplierRecord> findById(long id);

	record SupplierRecord(long id, String name, boolean active) {
	}
}
