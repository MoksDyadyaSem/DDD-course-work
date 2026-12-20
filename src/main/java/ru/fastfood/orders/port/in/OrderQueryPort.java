package ru.fastfood.orders.port.in;

import java.util.List;

public interface OrderQueryPort {

	List<OrderView> list(String status);

	OrderView get(long id);

	List<OrderView> kitchen();

	List<OrderView> ready();

	List<OrderView> history();

}
