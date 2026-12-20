package ru.fastfood.purchasing.port.out;

import java.util.Optional;

public interface PurchasingProductPort {

	Optional<ProductRef> findById(long id);

	record ProductRef(long id, String name, String unit) {
	}
}
