package ru.fastfood.purchasing.application;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import ru.fastfood.purchasing.domain.DeliveryStatus;
import ru.fastfood.purchasing.domain.SupplyOrderStatus;
import ru.fastfood.purchasing.domain.SupplyQuantities;
import ru.fastfood.purchasing.domain.SupplyTransitions;
import ru.fastfood.purchasing.port.in.SupplyCommandPort;
import ru.fastfood.purchasing.port.in.SupplyQueryPort;
import ru.fastfood.purchasing.port.in.SupplyViews.DeliveryLineView;
import ru.fastfood.purchasing.port.in.SupplyViews.DeliveryView;
import ru.fastfood.purchasing.port.in.SupplyViews.SupplierView;
import ru.fastfood.purchasing.port.in.SupplyViews.SupplyLineView;
import ru.fastfood.purchasing.port.in.SupplyViews.SupplyView;
import ru.fastfood.purchasing.port.out.PurchasingProductPort.ProductRef;
import ru.fastfood.purchasing.port.out.PurchasingProductPort;
import ru.fastfood.purchasing.port.out.SupplierCatalogPort.SupplierRecord;
import ru.fastfood.purchasing.port.out.SupplierCatalogPort;
import ru.fastfood.purchasing.port.out.SupplierGateway;
import ru.fastfood.purchasing.port.out.SupplyOrderStorePort.DeliveryLineRecord;
import ru.fastfood.purchasing.port.out.SupplyOrderStorePort.DeliveryRecord;
import ru.fastfood.purchasing.port.out.SupplyOrderStorePort.LineDraft;
import ru.fastfood.purchasing.port.out.SupplyOrderStorePort.OrderLineRecord;
import ru.fastfood.purchasing.port.out.SupplyOrderStorePort.OrderRecord;
import ru.fastfood.purchasing.port.out.SupplyOrderStorePort;
import ru.fastfood.shared.BusinessException;
import ru.fastfood.shared.port.RestaurantClock;
import ru.fastfood.shared.port.StockReceiptPort.ReceiptLine;
import ru.fastfood.shared.port.StockReceiptPort;

@Service
public class SupplyService implements SupplyCommandPort, SupplyQueryPort {

	private final SupplierCatalogPort suppliers;
	private final PurchasingProductPort products;
	private final SupplyOrderStorePort store;
	private final SupplierGateway supplierGateway;
	private final StockReceiptPort stockReceiptPort;
	private final RestaurantClock clock;

	public SupplyService(
			SupplierCatalogPort suppliers,
			PurchasingProductPort products,
			SupplyOrderStorePort store,
			SupplierGateway supplierGateway,
			StockReceiptPort stockReceiptPort,
			RestaurantClock clock) {
		this.suppliers = suppliers;
		this.products = products;
		this.store = store;
		this.supplierGateway = supplierGateway;
		this.stockReceiptPort = stockReceiptPort;
		this.clock = clock;
	}

	@Override
	@Transactional(readOnly = true)
	public List<SupplierView> listActiveSuppliers() {
		return suppliers.findActiveOrderedById().stream()
				.map(supplier -> new SupplierView(supplier.id(), supplier.name(), supplier.active()))
				.toList();
	}

	@Override
	@Transactional(readOnly = true)
	public List<SupplyView> list(String status) {
		SupplyOrderStatus filter = parseStatusFilter(status);
		return store.findAll(filter).stream().map(this::toView).toList();
	}

	@Override
	@Transactional(readOnly = true)
	public SupplyView get(long id) {
		return toView(requireOrder(id));
	}

	@Override
	@Transactional
	public SupplyView create(Long supplierId, List<LineInput> lines) {
		if (supplierId == null) {
			throw validation("Укажите поставщика");
		}
		SupplierRecord supplier = suppliers.findById(supplierId)
				.orElseThrow(() -> new BusinessException(404, "NOT_FOUND", "Поставщик не найден"));
		if (!supplier.active()) {
			throw new BusinessException(404, "NOT_FOUND", "Поставщик не найден");
		}
		List<LineDraft> drafts = validateLines(lines == null ? List.of() : lines);
		long id = store.insertDraft(supplierId, "tmp-" + UUID.randomUUID(), clock.now());
		store.updateSendKey(id, Long.toString(id));
		store.replaceLines(id, drafts);
		return get(id);
	}

	@Override
	@Transactional
	public SupplyView replaceLines(long id, List<LineInput> lines) {
		OrderRecord order = lockOrder(id);
		if (order.status() != SupplyOrderStatus.DRAFT) {
			throw new BusinessException(409, "SUPPLY_NOT_DRAFT", "Состав можно менять только в черновике");
		}
		store.replaceLines(id, validateLines(lines == null ? List.of() : lines));
		return get(id);
	}

	@Override
	@Transactional
	public SupplyView send(long id, boolean simulateFailure) {
		OrderRecord order = lockOrder(id);
		if (order.status().alreadySent()) {
			return toView(order);
		}
		if (!SupplyTransitions.canSend(order.status())) {
			throw new BusinessException(409, "SUPPLY_INVALID_TRANSITION", "Заказ нельзя отправить из текущего статуса");
		}
		List<OrderLineRecord> lines = store.findLines(id);
		if (lines.isEmpty()) {
			throw new BusinessException(409, "EMPTY_SUPPLY_ORDER", "Пустой заказ поставщику нельзя отправить");
		}
		for (OrderLineRecord line : lines) {
			if (!SupplyQuantities.isPositive(line.quantity())) {
				throw new BusinessException(409, "EMPTY_SUPPLY_ORDER", "Пустой заказ поставщику нельзя отправить");
			}
		}
		if (simulateFailure) {
			throw new BusinessException(409, "SEND_FAILED", "Отправка поставщику не удалась");
		}
		try {
			supplierGateway.send(order.id(), order.sendKey());
		}
		catch (RuntimeException ex) {
			throw new BusinessException(409, "SEND_FAILED", "Отправка поставщику не удалась");
		}
		store.markSent(id, clock.now());
		long deliveryId = store.insertDelivery(id, clock.now());
		for (OrderLineRecord line : lines) {
			store.insertDeliveryLine(deliveryId, line.id(), line.productId(), line.quantity());
		}
		return get(id);
	}

	@Override
	@Transactional
	public SupplyView respond(long id, String decision, String comment) {
		if (decision == null || decision.isBlank()) {
			throw validation("Укажите решение поставщика");
		}
		SupplyOrderStatus decided;
		try {
			decided = SupplyOrderStatus.valueOf(decision);
		}
		catch (IllegalArgumentException ex) {
			throw validation("Решение поставщика должно быть подтверждением или отказом");
		}
		if (decided != SupplyOrderStatus.CONFIRMED && decided != SupplyOrderStatus.REJECTED) {
			throw validation("Решение поставщика должно быть подтверждением или отказом");
		}
		OrderRecord order = lockOrder(id);
		if (order.status() == decided) {
			return toView(order);
		}
		if (order.status() == SupplyOrderStatus.CONFIRMED || order.status() == SupplyOrderStatus.REJECTED) {
			throw new BusinessException(409, "SUPPLY_INVALID_TRANSITION", "Решение поставщика уже зафиксировано");
		}
		if (!SupplyTransitions.canRespond(order.status())) {
			throw new BusinessException(409, "SUPPLY_INVALID_TRANSITION", "Ответ поставщика допустим только после отправки");
		}
		if (comment != null && comment.length() > 500) {
			throw validation("Комментарий ответа поставщика слишком длинный");
		}
		DeliveryRecord delivery = store.lockDeliveryByOrderId(id)
				.orElseThrow(() -> new BusinessException(409, "DELIVERY_INVALID_TRANSITION", "Поставка не найдена"));
		if (decided == SupplyOrderStatus.REJECTED && !SupplyTransitions.canCancelOnSupplierReject(delivery.status())) {
			throw new BusinessException(409, "DELIVERY_INVALID_TRANSITION", "Отказ поставщика возможен только до отгрузки");
		}
		store.markResponded(id, decided, comment, clock.now());
		if (decided == SupplyOrderStatus.REJECTED) {
			store.markCancelled(delivery.id(), clock.now());
		}
		return get(id);
	}

	@Override
	@Transactional
	public SupplyView dispatch(long id) {
		OrderRecord order = lockOrder(id);
		DeliveryRecord delivery = requireDelivery(id);
		if (delivery.status() == DeliveryStatus.DISPATCHED) {
			return toView(order);
		}
		if (!SupplyTransitions.canDispatch(order.status(), delivery.status())) {
			throw new BusinessException(409, "DELIVERY_INVALID_TRANSITION", "Отгрузка недопустима в текущем статусе");
		}
		store.markDispatched(delivery.id(), clock.now());
		return get(id);
	}

	@Override
	@Transactional
	public SupplyView arrive(long id) {
		lockOrder(id);
		DeliveryRecord delivery = requireDelivery(id);
		if (delivery.status() == DeliveryStatus.ARRIVED) {
			return get(id);
		}
		if (!SupplyTransitions.canArrive(delivery.status())) {
			throw new BusinessException(409, "DELIVERY_INVALID_TRANSITION", "Прибытие недопустимо в текущем статусе");
		}
		store.markArrived(delivery.id(), clock.now());
		return get(id);
	}

	@Override
	@Transactional
	public SupplyView check(long id, Boolean passed, String note, List<CheckLineInput> lines) {
		if (passed == null) {
			throw validation("Укажите результат проверки поставки");
		}
		if (note != null && note.length() > 500) {
			throw validation("Комментарий проверки слишком длинный");
		}
		lockOrder(id);
		DeliveryRecord delivery = requireDelivery(id);
		if (delivery.status() == DeliveryStatus.CHECKED) {
			if (passed.equals(delivery.checkPassed())) {
				return get(id);
			}
			throw new BusinessException(409, "DELIVERY_INVALID_TRANSITION", "Проверка уже зафиксирована");
		}
		if (!SupplyTransitions.canCheck(delivery.status())) {
			throw new BusinessException(409, "DELIVERY_INVALID_TRANSITION", "Проверка допустима только после прибытия");
		}
		List<DeliveryLineRecord> deliveryLines = store.findDeliveryLines(delivery.id());
		if (lines == null) {
			throw new BusinessException(409, "CHECK_LINES_INCOMPLETE", "Нужно проверить все линии поставки");
		}
		Set<Long> expected = new HashSet<>();
		for (DeliveryLineRecord line : deliveryLines) {
			expected.add(line.id());
		}
		Set<Long> seen = new HashSet<>();
		for (CheckLineInput line : lines) {
			if (line == null || line.lineId() == null) {
				throw new BusinessException(409, "CHECK_LINES_INCOMPLETE", "Нужно проверить все линии поставки");
			}
			if (!seen.add(line.lineId()) || !expected.contains(line.lineId())) {
				throw new BusinessException(409, "CHECK_LINES_INCOMPLETE", "Нужно проверить все линии поставки");
			}
			if (Boolean.TRUE.equals(passed) && line.expiryDate() == null) {
				throw validation("Укажите срок годности для каждой позиции поставки");
			}
		}
		if (!seen.equals(expected)) {
			throw new BusinessException(409, "CHECK_LINES_INCOMPLETE", "Нужно проверить все линии поставки");
		}
		for (CheckLineInput line : lines) {
			if (line.expiryDate() != null) {
				store.updateDeliveryLineExpiry(line.lineId(), line.expiryDate());
			}
		}
		store.markChecked(delivery.id(), passed, note, clock.now());
		return get(id);
	}

	@Override
	@Transactional
	public SupplyView accept(long id, boolean partialAcceptanceRequested) {
		if (partialAcceptanceRequested) {
			throw new BusinessException(409, "ACCEPTANCE_NOT_WHOLE", "Приёмка выполняется только целиком");
		}
		lockOrder(id);
		DeliveryRecord delivery = requireDelivery(id);
		if (delivery.status() == DeliveryStatus.ACCEPTED) {
			return get(id);
		}
		if (delivery.status() != DeliveryStatus.CHECKED) {
			throw new BusinessException(409, "CHECK_REQUIRED", "Приёмка требует проверки поставки");
		}
		if (!Boolean.TRUE.equals(delivery.checkPassed())) {
			throw new BusinessException(409, "DELIVERY_INVALID_TRANSITION", "Отрицательную проверку нельзя принять");
		}
		if (!SupplyTransitions.canAccept(delivery.status(), delivery.checkPassed())) {
			throw new BusinessException(409, "DELIVERY_INVALID_TRANSITION", "Приёмка недопустима в текущем статусе");
		}
		List<ReceiptLine> receiptLines = new ArrayList<>();
		for (DeliveryLineRecord line : store.findDeliveryLines(delivery.id())) {
			if (line.expiryDate() == null) {
				throw new BusinessException(409, "CHECK_REQUIRED", "Приёмка требует срок годности всех линий");
			}
			receiptLines.add(new ReceiptLine(line.id(), line.productId(), line.quantity(), line.expiryDate()));
		}
		store.markAccepted(delivery.id(), clock.now());
		stockReceiptPort.receiveAcceptedDelivery(delivery.id(), receiptLines);
		return get(id);
	}

	@Override
	@Transactional
	public SupplyView reject(long id) {
		lockOrder(id);
		DeliveryRecord delivery = requireDelivery(id);
		if (delivery.status() == DeliveryStatus.REJECTED) {
			return get(id);
		}
		if (delivery.status() != DeliveryStatus.CHECKED) {
			throw new BusinessException(409, "DELIVERY_INVALID_TRANSITION", "Отклонение допустимо только после проверки");
		}
		if (!SupplyTransitions.canReject(delivery.status(), delivery.checkPassed())) {
			throw new BusinessException(409, "DELIVERY_INVALID_TRANSITION", "Положительную проверку нельзя отклонить");
		}
		store.markRejected(delivery.id(), clock.now());
		return get(id);
	}

	@Override
	@Transactional
	public SupplyView requestReturn(long id) {
		lockOrder(id);
		DeliveryRecord delivery = requireDelivery(id);
		if (delivery.status() == DeliveryStatus.RETURN_REQUESTED || delivery.status() == DeliveryStatus.RETURNED) {
			return get(id);
		}
		if (!SupplyTransitions.canRequestReturn(delivery.status())) {
			throw new BusinessException(409, "DELIVERY_INVALID_TRANSITION", "Возврат можно запросить только после отказа");
		}
		store.markReturnRequested(delivery.id(), clock.now());
		return get(id);
	}

	@Override
	@Transactional
	public SupplyView confirmReturn(long id) {
		lockOrder(id);
		DeliveryRecord delivery = requireDelivery(id);
		if (delivery.status() == DeliveryStatus.RETURNED) {
			return get(id);
		}
		if (!SupplyTransitions.canReturn(delivery.status())) {
			throw new BusinessException(409, "DELIVERY_INVALID_TRANSITION", "Возврат подтверждается после запроса");
		}
		store.markReturned(delivery.id(), clock.now());
		return get(id);
	}

	private List<LineDraft> validateLines(List<LineInput> lines) {
		Set<Long> productsSeen = new HashSet<>();
		List<LineDraft> drafts = new ArrayList<>();
		for (LineInput line : lines) {
			if (line == null || line.productId() == null) {
				throw validation("Укажите продукт");
			}
			if (line.quantity() == null || !SupplyQuantities.isPositive(line.quantity())
					|| SupplyQuantities.exceedsScale(line.quantity())) {
				throw new BusinessException(400, "INVALID_QUANTITY", "Количество должно быть больше нуля");
			}
			if (!productsSeen.add(line.productId())) {
				throw validation("Один продукт можно указать только один раз");
			}
			ProductRef product = products.findById(line.productId())
					.orElseThrow(() -> new BusinessException(404, "PRODUCT_NOT_FOUND", "Продукт не найден",
							Map.of("productId", line.productId())));
			drafts.add(new LineDraft(product.id(), SupplyQuantities.normalize(line.quantity())));
		}
		return drafts;
	}

	private SupplyView toView(OrderRecord order) {
		List<SupplyLineView> lines = store.findLines(order.id()).stream()
				.map(line -> new SupplyLineView(line.id(), line.productId(), line.productName(), line.unit(),
						line.quantity()))
				.toList();
		DeliveryView deliveryView = store.findDeliveryByOrderId(order.id()).map(delivery -> {
			List<DeliveryLineView> deliveryLines = store.findDeliveryLines(delivery.id()).stream()
					.map(line -> new DeliveryLineView(line.id(), line.productId(), line.productName(), line.unit(),
							line.quantity(), line.expiryDate()))
					.toList();
			return new DeliveryView(delivery.id(), delivery.status().name(), delivery.checkPassed(), delivery.checkNote(),
					deliveryLines);
		}).orElse(null);
		return new SupplyView(
				order.id(),
				order.supplierId(),
				order.supplierName(),
				order.status().name(),
				order.sendKey(),
				order.createdAt(),
				order.sentAt(),
				order.respondedAt(),
				order.responseComment(),
				lines,
				deliveryView);
	}

	private OrderRecord requireOrder(long id) {
		return store.findById(id).orElseThrow(() -> new BusinessException(404, "NOT_FOUND", "Заказ поставщику не найден"));
	}

	private OrderRecord lockOrder(long id) {
		return store.lockById(id).orElseThrow(() -> new BusinessException(404, "NOT_FOUND", "Заказ поставщику не найден"));
	}

	private DeliveryRecord requireDelivery(long orderId) {
		return store.lockDeliveryByOrderId(orderId)
				.orElseThrow(() -> new BusinessException(409, "DELIVERY_INVALID_TRANSITION", "Поставка ещё не создана"));
	}

	private static SupplyOrderStatus parseStatusFilter(String status) {
		if (status == null || status.isBlank()) {
			return null;
		}
		try {
			return SupplyOrderStatus.valueOf(status);
		}
		catch (IllegalArgumentException ex) {
			throw new BusinessException(400, "VALIDATION_ERROR", "Неизвестный статус заказа поставщику");
		}
	}

	private static BusinessException validation(String message) {
		return new BusinessException(400, "VALIDATION_ERROR", message);
	}
}
