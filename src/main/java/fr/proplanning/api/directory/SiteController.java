package fr.proplanning.api.directory;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import fr.proplanning.api.common.ApiException;
import fr.proplanning.api.security.CurrentUser;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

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
@RequestMapping("/api/sites")
class SiteController {

	private static final String COLUMNS = " id_site AS id, nom AS name, adresse AS address, couleur AS color, archive AS archived";

	record Site(UUID id, String name, String address, String color, boolean archived) {
	}

	record Draft(@NotBlank(message = "Le nom est obligatoire.") String name, String address,
			@NotNull(message = "La couleur est obligatoire.") @Pattern(regexp = "#[0-9a-fA-F]{6}", message = "Couleur invalide.") String color) {

		Draft {
			name = name == null ? null : name.strip();
			address = address == null ? "" : address.strip();
		}
	}

	private final JdbcClient db;
	private final Clock clock;

	SiteController(JdbcClient db, Clock clock) {
		this.db = db;
		this.clock = clock;
	}

	@GetMapping
	List<Site> list(@AuthenticationPrincipal CurrentUser me) {
		return db.sql("SELECT" + COLUMNS + " FROM site WHERE id_entreprise = ? ORDER BY nom").param(me.companyId()).query(Site.class).list();
	}

	@PostMapping
	Site create(@AuthenticationPrincipal CurrentUser me, @Valid @RequestBody Draft body) {
		return db.sql("INSERT INTO site (nom, adresse, couleur, id_entreprise) VALUES (?, ?, ?, ?) RETURNING" + COLUMNS)
			.params(body.name(), body.address(), body.color(), me.companyId())
			.query(Site.class)
			.single();
	}

	@PutMapping("/{id}")
	Site update(@AuthenticationPrincipal CurrentUser me, @PathVariable UUID id, @Valid @RequestBody Draft body) {
		return db.sql("UPDATE site SET nom = ?, adresse = ?, couleur = ? WHERE id_entreprise = ? AND id_site = ? RETURNING" + COLUMNS)
			.params(body.name(), body.address(), body.color(), me.companyId(), id)
			.query(Site.class)
			.optional()
			.orElseThrow(ApiException::notFound);
	}

	/** Archive le site, seulement s'il n'est plus utilisé dans le futur. */
	@DeleteMapping("/{id}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@Transactional
	public void delete(@AuthenticationPrincipal CurrentUser me, @PathVariable UUID id) {
		// Verrouille le site d'abord : aucun créneau ne peut y être ajouté pendant la vérification.
		if (db.sql("UPDATE site SET archive = true WHERE id_site = ? AND id_entreprise = ?").params(id, me.companyId()).update() == 0) {
			throw ApiException.notFound();
		}
		if (exists("SELECT EXISTS (SELECT 1 FROM creneau WHERE id_site = ? AND date >= ?)", id, LocalDate.now(clock))) {
			throw ApiException.conflict("Des créneaux sont encore prévus sur ce site. Supprimez-les ou déplacez-les d’abord.");
		}
		if (exists("SELECT EXISTS (SELECT 1 FROM mission WHERE id_site = ? AND statut = 'OPEN')", id)) {
			throw ApiException.conflict("Une mission est encore ouverte sur ce site. Clôturez-la d’abord.");
		}
	}

	private boolean exists(String sql, Object... params) {
		return db.sql(sql).params(params).query(Boolean.class).single();
	}
}
