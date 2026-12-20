package ru.fastfood.purchasing.adapter.out.jdbc;

import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import ru.fastfood.purchasing.port.out.PurchasingProductPort;

@Repository
public class JdbcPurchasingProductCatalog implements PurchasingProductPort {

	private static final RowMapper<ProductRef> MAPPER = (rs, rowNum) -> new ProductRef(
			rs.getLong("id"),
			rs.getString("name"),
			rs.getString("unit"));

	private final JdbcTemplate jdbc;

	public JdbcPurchasingProductCatalog(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	@Override
	public Optional<ProductRef> findById(long id) {
		List<ProductRef> rows = jdbc.query("SELECT id, name, unit FROM product WHERE id = ?", MAPPER, id);
		return rows.stream().findFirst();
	}
}
