package ru.fastfood.purchasing.port.in;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import ru.fastfood.purchasing.port.in.SupplyViews.SupplyView;

public interface SupplyCommandPort {

	SupplyView create(Long supplierId, List<LineInput> lines);

	SupplyView replaceLines(long id, List<LineInput> lines);

	SupplyView send(long id, boolean simulateFailure);

	SupplyView respond(long id, String decision, String comment);

	SupplyView dispatch(long id);

	SupplyView arrive(long id);

	SupplyView check(long id, Boolean passed, String note, List<CheckLineInput> lines);

	SupplyView accept(long id, boolean partialAcceptanceRequested);

	SupplyView reject(long id);

	SupplyView requestReturn(long id);

	SupplyView confirmReturn(long id);

	record LineInput(Long productId, BigDecimal quantity) {
	}

	record CheckLineInput(Long lineId, LocalDate expiryDate) {
	}

}
