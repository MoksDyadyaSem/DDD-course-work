package ru.fastfood.inventory.adapter.out.jdbc;

import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import ru.fastfood.inventory.port.out.ProductCatalogPort;

@Repository
public class JdbcProductCatalog implements ProductCatalogPort {

	private static final RowMapper<ProductRecord> MAPPER = (rs, rowNum) -> new ProductRecord(
			rs.getLong("id"),
			rs.getString("sku"),
			rs.getString("name"),
			rs.getString("unit"),
			rs.getBigDecimal("critical_threshold"));

	private final JdbcTemplate jdbc;

	public JdbcProductCatalog(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	@Override
	public List<ProductRecord> findAllOrderedById() {
		return jdbc.query("SELECT id, sku, name, unit, critical_threshold FROM product ORDER BY id ASC", MAPPER);
	}

	@Override
	public Optional<ProductRecord> findById(long id) {
		List<ProductRecord> rows = jdbc.query(
				"SELECT id, sku, name, unit, critical_threshold FROM product WHERE id = ?",
				MAPPER,
				id);
		return rows.stream().findFirst();
	}
}
