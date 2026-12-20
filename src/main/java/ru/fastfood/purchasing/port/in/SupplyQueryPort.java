package ru.fastfood.purchasing.port.in;

import java.util.List;

import ru.fastfood.purchasing.port.in.SupplyViews.SupplierView;
import ru.fastfood.purchasing.port.in.SupplyViews.SupplyView;

public interface SupplyQueryPort {

	List<SupplierView> listActiveSuppliers();

	List<SupplyView> list(String status);

	SupplyView get(long id);

}
