package ru.fastfood.purchasing.adapter.out.supplier;

import org.springframework.stereotype.Component;

import ru.fastfood.purchasing.port.out.SupplierGateway;

/**
 * In-process supplier simulator. It never calls an external service and always succeeds.
 * Send failures are requested by the API flag {@code simulateFailure} or by a replacement adapter.
 */
@Component
public class InProcessSupplierGateway implements SupplierGateway {

	@Override
	public void send(long supplyOrderId, String sendKey) {
		// The supplier is simulated inside this process; a successful return means the order was handed over.
	}
}
