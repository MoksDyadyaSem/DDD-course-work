package ru.fastfood.purchasing.web;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import ru.fastfood.purchasing.application.SupplyService;
import ru.fastfood.purchasing.application.SupplyService.CheckLineInput;
import ru.fastfood.purchasing.application.SupplyService.LineInput;
import ru.fastfood.purchasing.application.SupplyViews.SupplyView;
import ru.fastfood.shared.BusinessException;

@RestController
public class SupplyController {

	private final SupplyService supplies;

	public SupplyController(SupplyService supplies) {
		this.supplies = supplies;
	}

	@GetMapping("/api/supplies")
	public List<SupplyView> list(@RequestParam(required = false) String status) {
		return supplies.list(status);
	}

	@GetMapping("/api/supplies/{id}")
	public SupplyView get(@PathVariable long id) {
		return supplies.get(id);
	}

	@PostMapping("/api/supplies")
	@ResponseStatus(HttpStatus.CREATED)
	public SupplyView create(@RequestBody CreateSupplyRequest request) {
		if (request == null) {
			throw new BusinessException(400, "VALIDATION_ERROR", "Тело запроса обязательно");
		}
		List<LineInput> lines = request.lines() == null ? List.of() : request.lines().stream()
				.map(line -> new LineInput(line.productId(), line.quantity()))
				.toList();
		return supplies.create(request.supplierId(), lines);
	}

	@PutMapping("/api/supplies/{id}/lines")
	public SupplyView replaceLines(@PathVariable long id, @RequestBody LinesRequest request) {
		if (request == null) {
			throw new BusinessException(400, "VALIDATION_ERROR", "Тело запроса обязательно");
		}
		List<LineInput> lines = request.lines() == null ? List.of() : request.lines().stream()
				.map(line -> new LineInput(line.productId(), line.quantity()))
				.toList();
		return supplies.replaceLines(id, lines);
	}

	@PostMapping("/api/supplies/{id}/send")
	public SupplyView send(@PathVariable long id, @RequestBody(required = false) SendRequest request) {
		boolean simulateFailure = request != null && Boolean.TRUE.equals(request.simulateFailure());
		return supplies.send(id, simulateFailure);
	}

	@PostMapping("/api/supplies/{id}/respond")
	public SupplyView respond(@PathVariable long id, @RequestBody RespondRequest request) {
		if (request == null) {
			throw new BusinessException(400, "VALIDATION_ERROR", "Тело запроса обязательно");
		}
		return supplies.respond(id, request.decision(), request.comment());
	}

	@PostMapping("/api/supplies/{id}/dispatch")
	public SupplyView dispatch(@PathVariable long id) {
		return supplies.dispatch(id);
	}

	@PostMapping("/api/supplies/{id}/arrive")
	public SupplyView arrive(@PathVariable long id) {
		return supplies.arrive(id);
	}

	@PostMapping("/api/supplies/{id}/check")
	public SupplyView check(@PathVariable long id, @RequestBody CheckRequest request) {
		if (request == null) {
			throw new BusinessException(400, "VALIDATION_ERROR", "Тело запроса обязательно");
		}
		List<CheckLineInput> lines = request.lines() == null ? null : request.lines().stream()
				.map(line -> new CheckLineInput(line.lineId(), line.expiryDate()))
				.toList();
		return supplies.check(id, request.passed(), request.note(), lines);
	}

	@PostMapping("/api/supplies/{id}/accept")
	public SupplyView accept(@PathVariable long id, @RequestBody(required = false) Map<String, Object> body) {
		boolean partial = body != null && (body.containsKey("lineIds") || body.containsKey("lines")
				|| body.containsKey("deliveryLineIds"));
		return supplies.accept(id, partial);
	}

	@PostMapping("/api/supplies/{id}/reject")
	public SupplyView reject(@PathVariable long id) {
		return supplies.reject(id);
	}

	@PostMapping("/api/supplies/{id}/return-request")
	public SupplyView requestReturn(@PathVariable long id) {
		return supplies.requestReturn(id);
	}

	@PostMapping("/api/supplies/{id}/return")
	public SupplyView confirmReturn(@PathVariable long id) {
		return supplies.confirmReturn(id);
	}

	public record CreateSupplyRequest(Long supplierId, List<LineRequest> lines) {
	}

	public record LinesRequest(List<LineRequest> lines) {
	}

	public record LineRequest(Long productId, BigDecimal quantity) {
	}

	public record SendRequest(Boolean simulateFailure) {
	}

	public record RespondRequest(String decision, String comment) {
	}

	public record CheckRequest(Boolean passed, String note, List<CheckLineRequest> lines) {
	}

	public record CheckLineRequest(Long lineId, LocalDate expiryDate) {
	}
}
