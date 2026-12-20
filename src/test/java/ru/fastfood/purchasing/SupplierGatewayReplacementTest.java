package ru.fastfood.purchasing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import ru.fastfood.purchasing.adapter.out.supplier.InProcessSupplierGateway;
import ru.fastfood.purchasing.port.out.SupplierGateway;

class SupplierGatewayReplacementTest {

	@Test
	void inProcessGatewaySucceedsWithoutExternalCall() {
		SupplierGateway gateway = new InProcessSupplierGateway();
		gateway.send(10L, "10");
	}

	@Test
	void replacementGatewayCanFailWithoutChangingThePort() {
		List<String> calls = new ArrayList<>();
		SupplierGateway failing = (supplyOrderId, sendKey) -> {
			calls.add(sendKey);
			throw new IllegalStateException("simulated supplier outage");
		};
		assertThrows(IllegalStateException.class, () -> failing.send(10L, "10"));
		assertEquals(List.of("10"), calls);
	}
}
