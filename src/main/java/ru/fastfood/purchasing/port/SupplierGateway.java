package ru.fastfood.purchasing.port;

public interface SupplierGateway {

	void send(long supplyOrderId, String sendKey);
}
