package ru.fastfood.inventory.web;

import java.math.BigDecimal;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import ru.fastfood.inventory.application.InventoryCommandService;
import ru.fastfood.inventory.application.InventoryCommandService.CountLineInput;
import ru.fastfood.inventory.application.InventoryQueryService;
import ru.fastfood.inventory.application.InventoryViews.AckView;
import ru.fastfood.inventory.application.InventoryViews.CountView;
import ru.fastfood.inventory.application.InventoryViews.InventoryItemView;
import ru.fastfood.inventory.application.InventoryViews.NeedsView;
import ru.fastfood.inventory.application.InventoryViews.WriteOffView;
import ru.fastfood.shared.BusinessException;

@RestController
public class InventoryController {

	private final InventoryQueryService queries;
	private final InventoryCommandService commands;

	public InventoryController(InventoryQueryService queries, InventoryCommandService commands) {
		this.queries = queries;
		this.commands = commands;
	}

	@GetMapping("/api/inventory")
	public List<InventoryItemView> list() {
		return queries.listInventory();
	}

	@GetMapping("/api/inventory/needs")
	public NeedsView needs() {
		return queries.needs();
	}

	@GetMapping("/api/inventory/{productId}")
	public InventoryItemView get(@PathVariable long productId) {
		return queries.getInventory(productId);
	}

	@PostMapping("/api/inventory/needs/{noticeId}/ack")
	public AckView ack(@PathVariable long noticeId) {
		return commands.acknowledge(noticeId);
	}

	@PostMapping("/api/inventory/consume")
	public InventoryItemView consume(@RequestBody ConsumeRequest request) {
		if (request == null) {
			throw new BusinessException(400, "VALIDATION_ERROR", "Тело запроса обязательно");
		}
		return commands.consume(request.productId(), request.quantity());
	}

	@PostMapping("/api/inventory/writeoff")
	public WriteOffView writeOff() {
		return commands.writeOffExpired();
	}

	@PostMapping("/api/inventory/counts")
	@ResponseStatus(HttpStatus.CREATED)
	public CountView count(@RequestBody CountRequest request) {
		if (request == null) {
			throw new BusinessException(400, "VALIDATION_ERROR", "Тело запроса обязательно");
		}
		List<CountLineInput> lines = request.lines() == null ? null : request.lines().stream()
				.map(line -> line == null ? null : new CountLineInput(line.batchId(), line.countedQuantity()))
				.toList();
		return commands.count(request.productId(), request.stockVersion(), lines);
	}

	@GetMapping("/api/inventory/counts/{countId}")
	public CountView getCount(@PathVariable long countId) {
		return queries.getCount(countId);
	}

	@PostMapping("/api/inventory/counts/{countId}/adjust")
	public InventoryItemView adjust(@PathVariable long countId) {
		return commands.adjust(countId);
	}

	public record ConsumeRequest(Long productId, BigDecimal quantity, String reason) {
	}

	public record CountRequest(Long productId, Long stockVersion, List<CountLineRequest> lines) {
	}

	public record CountLineRequest(Long batchId, BigDecimal countedQuantity) {
	}
}
