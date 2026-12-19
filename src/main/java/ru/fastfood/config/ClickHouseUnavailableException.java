package ru.fastfood.config;

public class ClickHouseUnavailableException extends RuntimeException {

	public ClickHouseUnavailableException(String message) {
		super(message);
	}

	public ClickHouseUnavailableException(String message, Throwable cause) {
		super(message, cause);
	}

}
