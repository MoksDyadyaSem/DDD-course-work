package ru.fastfood.web;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.CannotSerializeTransactionException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DeadlockLoserDataAccessException;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import ru.fastfood.config.ClickHouseUnavailableException;
import ru.fastfood.shared.BusinessException;

@SpringBootTest
@AutoConfigureMockMvc
@Import(ApiExceptionHandlerTest.ProbeController.class)
class ApiExceptionHandlerTest {

	@Autowired
	private MockMvc mockMvc;

	@Test
	void businessRuleUsesContractJson() throws Exception {
		mockMvc.perform(get("/__scaffold/errors/business"))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("INSUFFICIENT_STOCK"))
				.andExpect(jsonPath("$.category").value("BUSINESS_RULE"))
				.andExpect(jsonPath("$.message").value("Недостаточно пригодного запаса"))
				.andExpect(jsonPath("$.details.productId").value(1));
	}

	@Test
	void staleCountIsConflict() throws Exception {
		mockMvc.perform(get("/__scaffold/errors/stale"))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("STALE_INVENTORY_COUNT"))
				.andExpect(jsonPath("$.category").value("CONFLICT"));
	}

	@Test
	void validationUsesContractJson() throws Exception {
		mockMvc.perform(post("/__scaffold/errors/validation")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"name\":\"\",\"quantity\":0}"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
				.andExpect(jsonPath("$.category").value("VALIDATION"));
	}

	@Test
	void clickHouseUnavailableIs503() throws Exception {
		mockMvc.perform(get("/__scaffold/errors/analytics"))
				.andExpect(status().isServiceUnavailable())
				.andExpect(jsonPath("$.code").value("ANALYTICS_UNAVAILABLE"))
				.andExpect(jsonPath("$.category").value("ANALYTICS_UNAVAILABLE"));
	}

	@Test
	void unexpectedErrorHidesSqlAndSecrets() throws Exception {
		mockMvc.perform(get("/__scaffold/errors/boom"))
				.andExpect(status().isInternalServerError())
				.andExpect(jsonPath("$.code").value("INTERNAL"))
				.andExpect(jsonPath("$.category").value("INTERNAL"))
				.andExpect(jsonPath("$.message").value("Внутренняя ошибка"))
				.andExpect(jsonPath("$.details").isEmpty());
	}

	@Test
	void deadlockIsConcurrentModification() throws Exception {
		mockMvc.perform(get("/__scaffold/errors/deadlock"))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("CONCURRENT_MODIFICATION"))
				.andExpect(jsonPath("$.category").value("CONFLICT"))
				.andExpect(jsonPath("$.details").isEmpty())
				.andExpect(jsonPath("$.message").value(
						"Операция не выполнена из-за одновременного изменения данных. Повторите запрос."));
	}

	@Test
	void lockTimeoutIsConcurrentModification() throws Exception {
		mockMvc.perform(get("/__scaffold/errors/lock"))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("CONCURRENT_MODIFICATION"))
				.andExpect(jsonPath("$.category").value("CONFLICT"))
				.andExpect(jsonPath("$.details").isEmpty());
	}

	@Test
	void serializationFailureIsConcurrentModification() throws Exception {
		mockMvc.perform(get("/__scaffold/errors/serialization"))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("CONCURRENT_MODIFICATION"))
				.andExpect(jsonPath("$.category").value("CONFLICT"))
				.andExpect(jsonPath("$.details").isEmpty());
	}

	@Test
	void integrityConstraintRemainsConflict() throws Exception {
		mockMvc.perform(get("/__scaffold/errors/constraint"))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("CONCURRENT_MODIFICATION"))
				.andExpect(jsonPath("$.category").value("CONFLICT"))
				.andExpect(jsonPath("$.message").value("Конфликт данных"));
	}

	@Test
	void ordinaryDataAccessErrorRemainsInternal() throws Exception {
		mockMvc.perform(get("/__scaffold/errors/data-access"))
				.andExpect(status().isInternalServerError())
				.andExpect(jsonPath("$.code").value("INTERNAL"))
				.andExpect(jsonPath("$.category").value("INTERNAL"))
				.andExpect(jsonPath("$.message").value("Внутренняя ошибка"))
				.andExpect(jsonPath("$.details").isEmpty());
	}

	@Test
	void missingFaviconIsNotFound() throws Exception {
		mockMvc.perform(get("/favicon.ico"))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("NOT_FOUND"))
				.andExpect(jsonPath("$.category").value("NOT_FOUND"))
				.andExpect(jsonPath("$.message").value("Ресурс не найден"))
				.andExpect(jsonPath("$.details").isEmpty());
	}

	@Test
	void unknownApiPathIsNotFound() throws Exception {
		mockMvc.perform(get("/api/nonexistent"))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("NOT_FOUND"))
				.andExpect(jsonPath("$.category").value("NOT_FOUND"))
				.andExpect(jsonPath("$.details").isEmpty());
	}

	@Test
	void browserHtmlNavigationGetsSafeHtmlNotFound() throws Exception {
		mockMvc.perform(get("/no-such-page").accept(MediaType.TEXT_HTML))
				.andExpect(status().isNotFound())
				.andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML))
				.andExpect(content().string(containsString("Страница не найдена")))
				.andExpect(content().string(containsString("href=\"/\"")))
				.andExpect(content().string(containsString("rel=\"icon\"")))
				.andExpect(content().string(containsString("href=\"/favicon.svg\"")))
				.andExpect(content().string(not(containsString("/no-such-page"))))
				.andExpect(content().string(not(containsString("http://"))))
				.andExpect(content().string(not(containsString("https://"))));
	}

	@Test
	void apiPathKeepsJsonEvenWhenBrowserAsksHtml() throws Exception {
		mockMvc.perform(get("/api/nope").accept(MediaType.TEXT_HTML))
				.andExpect(status().isNotFound())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
				.andExpect(jsonPath("$.code").value("NOT_FOUND"))
				.andExpect(jsonPath("$.category").value("NOT_FOUND"))
				.andExpect(jsonPath("$.details").isEmpty());
	}

	@Test
	void missingAcceptKeepsJsonNotFound() throws Exception {
		mockMvc.perform(get("/no-such-page"))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("NOT_FOUND"))
				.andExpect(jsonPath("$.category").value("NOT_FOUND"))
				.andExpect(jsonPath("$.message").value("Ресурс не найден"))
				.andExpect(jsonPath("$.details").isEmpty());
	}

	@Test
	void htmlAcceptWithZeroQualityKeepsJsonNotFound() throws Exception {
		mockMvc.perform(get("/no-such-page").header("Accept", "text/html;q=0"))
				.andExpect(status().isNotFound())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
				.andExpect(jsonPath("$.code").value("NOT_FOUND"))
				.andExpect(jsonPath("$.category").value("NOT_FOUND"));
	}

	@Test
	void invalidAcceptKeepsJsonNotFound() throws Exception {
		mockMvc.perform(get("/no-such-page").header("Accept", "not a media type"))
				.andExpect(status().isNotFound())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
				.andExpect(jsonPath("$.code").value("NOT_FOUND"))
				.andExpect(jsonPath("$.category").value("NOT_FOUND"));
	}

	@Test
	void existingFaviconSvgIsServed() throws Exception {
		mockMvc.perform(get("/favicon.svg"))
				.andExpect(status().isOk());
	}

	@RestController
	static class ProbeController {

		@GetMapping("/__scaffold/errors/business")
		void business() {
			throw new BusinessException(409, "INSUFFICIENT_STOCK", "Недостаточно пригодного запаса",
					Map.of("productId", 1, "requested", 8.0, "available", 7.0));
		}

		@GetMapping("/__scaffold/errors/stale")
		void stale() {
			throw new BusinessException(409, "STALE_INVENTORY_COUNT", "Подсчёт устарел");
		}

		@PostMapping("/__scaffold/errors/validation")
		void validation(@Valid @RequestBody SampleRequest request) {
		}

		@GetMapping("/__scaffold/errors/analytics")
		void analytics() {
			throw new ClickHouseUnavailableException("ClickHouse connection failed.");
		}

		@GetMapping("/__scaffold/errors/boom")
		void boom() {
			throw new IllegalStateException("SELECT * FROM secret WHERE password='hidden'");
		}

		@GetMapping("/__scaffold/errors/deadlock")
		void deadlock() {
			throw new DeadlockLoserDataAccessException(
					"Deadlock found when trying to get lock; SELECT password FROM stock_item",
					new RuntimeException("SQL deadlock"));
		}

		@GetMapping("/__scaffold/errors/lock")
		void lock() {
			throw new CannotAcquireLockException(
					"could not obtain lock on row; password=hidden",
					new RuntimeException("lock timeout"));
		}

		@GetMapping("/__scaffold/errors/serialization")
		void serialization() {
			throw new CannotSerializeTransactionException(
					"could not serialize access due to concurrent update",
					new RuntimeException("serialization failure"));
		}

		@GetMapping("/__scaffold/errors/constraint")
		void constraint() {
			throw new DataIntegrityViolationException(
					"duplicate key value violates unique constraint uq_stock_item_product");
		}

		@GetMapping("/__scaffold/errors/data-access")
		void dataAccess() {
			throw new DataAccessResourceFailureException(
					"Connection failed jdbc:postgresql://db/fastfood?password=hidden");
		}

	}

	record SampleRequest(@NotBlank String name, @Min(1) int quantity) {
	}

}
