package ru.fastfood.orders.port.out;

import java.util.List;
import java.util.Optional;

import ru.fastfood.orders.domain.CustomerOrder;
import ru.fastfood.orders.domain.OrderStatus;

public interface CustomerOrderRepository {

	CustomerOrder insert(CustomerOrder order);

	Optional<CustomerOrder> findById(long id);

	Optional<CustomerOrder> lockById(long id);

	void save(CustomerOrder order);

	List<CustomerOrder> findAll(OrderStatus status);

	List<CustomerOrder> findKitchen();

	List<CustomerOrder> findReady();

	List<CustomerOrder> findHistory();

}
