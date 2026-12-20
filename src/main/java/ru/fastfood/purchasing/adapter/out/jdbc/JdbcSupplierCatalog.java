package ru.fastfood.purchasing.adapter.out.jdbc;

import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import ru.fastfood.purchasing.port.out.SupplierCatalogPort;

@Repository
public class JdbcSupplierCatalog implements SupplierCatalogPort {

	private static final RowMapper<SupplierRecord> MAPPER = (rs, rowNum) -> new SupplierRecord(
			rs.getLong("id"),
			rs.getString("name"),
			rs.getBoolean("active"));

	private final JdbcTemplate jdbc;

	public JdbcSupplierCatalog(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	@Override
	public List<SupplierRecord> findActiveOrderedById() {
		return jdbc.query("SELECT id, name, active FROM supplier WHERE active = TRUE ORDER BY id ASC", MAPPER);
	}

	@Override
	public Optional<SupplierRecord> findById(long id) {
		List<SupplierRecord> rows = jdbc.query("SELECT id, name, active FROM supplier WHERE id = ?", MAPPER, id);
		return rows.stream().findFirst();
	}
}
