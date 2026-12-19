package ru.fastfood.orders.adapter.web;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import ru.fastfood.orders.application.OrderCommandHandler;
import ru.fastfood.orders.application.OrderQueryHandler;
import ru.fastfood.orders.application.OrderView;
import ru.fastfood.shared.BusinessException;

@RestController
@RequestMapping("/api/orders")
public class OrderController {

	private final OrderCommandHandler commands;
	private final OrderQueryHandler queries;

	public OrderController(OrderCommandHandler commands, OrderQueryHandler queries) {
		this.commands = commands;
		this.queries = queries;
	}

	@GetMapping
	public List<OrderView> list(@RequestParam(required = false) String status) {
		return queries.list(status);
	}

	@GetMapping("/kitchen")
	public List<OrderView> kitchen() {
		return queries.kitchen();
	}

	@GetMapping("/ready")
	public List<OrderView> ready() {
		return queries.ready();
	}

	@GetMapping("/history")
	public List<OrderView> history() {
		return queries.history();
	}

	@GetMapping("/{id}")
	public OrderView get(@PathVariable long id) {
		return queries.get(id);
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	public OrderView create() {
		return commands.createDraft();
	}

	@PostMapping("/{id}/items")
	public OrderView addItem(@PathVariable long id, @RequestBody AddItemRequest body) {
		requireBody(body);
		if (body.dishId() == null || body.quantity() == null) {
			throw new BusinessException(400, "VALIDATION_ERROR", "Нужны dishId и quantity");
		}
		return commands.addItem(id, body.dishId(), body.quantity());
	}

	@PatchMapping("/{id}/items/{itemId}")
	public OrderView changeItem(@PathVariable long id, @PathVariable long itemId, @RequestBody ChangeItemRequest body) {
		requireBody(body);
		if (body.quantity() == null) {
			throw new BusinessException(400, "VALIDATION_ERROR", "Нужен quantity");
		}
		return commands.changeItem(id, itemId, body.quantity());
	}

	@DeleteMapping("/{id}/items/{itemId}")
	public OrderView removeItem(@PathVariable long id, @PathVariable long itemId) {
		return commands.removeItem(id, itemId);
	}

	@PostMapping("/{id}/place")
	public OrderView place(@PathVariable long id) {
		return commands.place(id);
	}

	@PostMapping("/{id}/start")
	public OrderView start(@PathVariable long id) {
		return commands.start(id);
	}

	@PostMapping("/{id}/items/{itemId}/prepare")
	public OrderView prepare(@PathVariable long id, @PathVariable long itemId) {
		return commands.prepareItem(id, itemId);
	}

	@PostMapping("/{id}/complete")
	public OrderView complete(@PathVariable long id) {
		return commands.complete(id);
	}

	@PostMapping("/{id}/cancel")
	public OrderView cancel(@PathVariable long id) {
		return commands.cancel(id);
	}

	private static void requireBody(Object body) {
		if (body == null) {
			throw new BusinessException(400, "VALIDATION_ERROR", "Некорректный запрос");
		}
	}

	public record AddItemRequest(Long dishId, Integer quantity) {
	}

	public record ChangeItemRequest(Integer quantity) {
	}

}
