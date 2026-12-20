package ru.fastfood.inventory.port.in;

import java.math.BigDecimal;
import java.util.List;

import ru.fastfood.inventory.port.in.InventoryViews.AckView;
import ru.fastfood.inventory.port.in.InventoryViews.CountView;
import ru.fastfood.inventory.port.in.InventoryViews.InventoryItemView;
import ru.fastfood.inventory.port.in.InventoryViews.WriteOffView;

public interface InventoryCommandPort {

	InventoryItemView consume(Long productId, BigDecimal quantity);

	WriteOffView writeOffExpired();

	CountView count(Long productId, Long stockVersion, List<CountLineInput> lines);

	InventoryItemView adjust(long countId);

	AckView acknowledge(long noticeId);

	record CountLineInput(Long batchId, BigDecimal countedQuantity) {
	}

}
