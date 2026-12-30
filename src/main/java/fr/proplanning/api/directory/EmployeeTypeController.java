package fr.proplanning.api.directory;

import java.util.List;
import java.util.UUID;

import fr.proplanning.api.common.ApiException;
import fr.proplanning.api.security.CurrentUser;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/employee-types")
class EmployeeTypeController {

	record EmployeeType(UUID id, String name) {
	}

	record Draft(@NotBlank(message = "Le nom est obligatoire.") String name) {
	}

	private final JdbcClient db;

	EmployeeTypeController(JdbcClient db) {
		this.db = db;
	}

	@GetMapping
	List<EmployeeType> list(@AuthenticationPrincipal CurrentUser me) {
		return db.sql("SELECT id_type AS id, libelle AS name FROM type_salarie WHERE id_entreprise = ? ORDER BY libelle")
			.param(me.companyId())
			.query(EmployeeType.class)
			.list();
	}

	@PostMapping
	EmployeeType create(@AuthenticationPrincipal CurrentUser me, @Valid @RequestBody Draft body) {
		return save("INSERT INTO type_salarie (libelle, id_entreprise) VALUES (?, ?)", body.name().strip(), me.companyId());
	}

	@PutMapping("/{id}")
	EmployeeType update(@AuthenticationPrincipal CurrentUser me, @PathVariable UUID id, @Valid @RequestBody Draft body) {
		return save("UPDATE type_salarie SET libelle = ? WHERE id_entreprise = ? AND id_type = ?", body.name().strip(), me.companyId(), id);
	}

	private EmployeeType save(String sql, Object... params) {
		try {
			return db.sql(sql + " RETURNING id_type AS id, libelle AS name")
				.params(params)
				.query(EmployeeType.class)
				.optional()
				.orElseThrow(ApiException::notFound);
		}
		catch (DuplicateKeyException e) {
			throw ApiException.conflict("Ce type existe déjà.");
		}
	}

	@DeleteMapping("/{id}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@Transactional
	public void delete(@AuthenticationPrincipal CurrentUser me, @PathVariable UUID id) {
		boolean used = db.sql("SELECT EXISTS (SELECT 1 FROM salarie WHERE id_type = ? AND id_entreprise = ? AND NOT archive)")
			.params(id, me.companyId())
			.query(Boolean.class)
			.single();
		if (used) {
			throw ApiException.conflict("Ce type est encore attribué à des salariés.");
		}
		db.sql("UPDATE salarie SET id_type = NULL WHERE id_type = ? AND id_entreprise = ? AND archive").params(id, me.companyId()).update();
		if (db.sql("DELETE FROM type_salarie WHERE id_type = ? AND id_entreprise = ?").params(id, me.companyId()).update() == 0) {
			throw ApiException.notFound();
		}
	}
}
