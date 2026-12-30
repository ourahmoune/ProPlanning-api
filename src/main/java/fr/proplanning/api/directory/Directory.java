package fr.proplanning.api.directory;

import java.util.Collection;
import java.util.UUID;

import fr.proplanning.api.common.ApiException;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/**
 * Vérifie qu'un salarié ou un site existe dans l'entreprise et n'est pas archivé, et le verrouille
 * jusqu'à la fin de la transaction pour qu'il ne soit pas archivé ou réservé entre-temps.
 */
@Service
public class Directory {

	private final JdbcClient db;

	Directory(JdbcClient db) {
		this.db = db;
	}

	public void lockActiveSite(UUID companyId, UUID siteId) {
		check("SELECT archive FROM site WHERE id_site = ? AND id_entreprise = ? FOR SHARE", siteId, companyId);
	}

	/** Toujours dans le même ordre, pour éviter les interblocages. */
	public void lockActiveEmployees(UUID companyId, Collection<UUID> employeeIds) {
		employeeIds.stream()
			.distinct()
			.sorted()
			.forEach(id -> check("SELECT archive FROM salarie WHERE id_salarie = ? AND id_entreprise = ? FOR UPDATE", id, companyId));
	}

	private void check(String sql, UUID id, UUID companyId) {
		boolean archived = db.sql(sql).params(id, companyId).query(Boolean.class).optional().orElseThrow(ApiException::notFound);
		if (archived) {
			throw ApiException.conflict("Cet élément a été supprimé.");
		}
	}
}
