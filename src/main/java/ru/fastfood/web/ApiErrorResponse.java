package ru.fastfood.web;

import java.util.Map;

public record ApiErrorResponse(String code, String category, String message, Map<String, Object> details) {

	public ApiErrorResponse {
		details = details == null ? Map.of() : Map.copyOf(details);
	}

}
