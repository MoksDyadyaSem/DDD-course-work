package ru.fastfood.inventory.port.in;

import java.util.List;

import ru.fastfood.inventory.port.in.InventoryViews.CountView;
import ru.fastfood.inventory.port.in.InventoryViews.InventoryItemView;
import ru.fastfood.inventory.port.in.InventoryViews.NeedsView;
import ru.fastfood.inventory.port.in.InventoryViews.ProductView;

public interface InventoryQueryPort {

	List<ProductView> listProducts();

	ProductView getProduct(long id);

	List<InventoryItemView> listInventory();

	InventoryItemView getInventory(long productId);

	NeedsView needs();

	CountView getCount(long countId);

}
