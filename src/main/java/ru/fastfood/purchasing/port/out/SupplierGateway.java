package ru.fastfood.purchasing.port.out;

public interface SupplierGateway {

	void send(long supplyOrderId, String sendKey);
}
