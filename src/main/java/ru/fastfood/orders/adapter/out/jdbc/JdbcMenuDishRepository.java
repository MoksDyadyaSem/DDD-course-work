package ru.fastfood.orders.adapter.out.jdbc;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import ru.fastfood.orders.domain.MenuDish;
import ru.fastfood.orders.port.out.MenuDishRepository;

@Repository
public class JdbcMenuDishRepository implements MenuDishRepository {

	private final JdbcTemplate jdbc;

	public JdbcMenuDishRepository(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	@Override
	public List<MenuDish> findActive() {
		return jdbc.query(
				"SELECT id, name, price, active FROM menu_dish WHERE active = TRUE ORDER BY id ASC",
				this::map);
	}

	@Override
	public Optional<MenuDish> findById(long id) {
		List<MenuDish> rows = jdbc.query(
				"SELECT id, name, price, active FROM menu_dish WHERE id = ?",
				this::map,
				id);
		return rows.stream().findFirst();
	}

	private MenuDish map(ResultSet rs, int rowNum) throws SQLException {
		return new MenuDish(
				rs.getLong("id"),
				rs.getString("name"),
				rs.getBigDecimal("price").setScale(2),
				rs.getBoolean("active"));
	}

}
