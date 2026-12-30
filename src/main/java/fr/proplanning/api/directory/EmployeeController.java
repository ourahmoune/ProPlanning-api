package fr.proplanning.api.directory;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import fr.proplanning.api.auth.Accounts;
import fr.proplanning.api.common.ApiException;
import fr.proplanning.api.security.CurrentUser;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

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
@RequestMapping("/api/employees")
class EmployeeController {

	private static final String COLUMNS = """
			\sid_salarie AS id, prenom AS first_name, nom AS last_name, email, telephone AS phone, id_type AS type_id, archive AS archived""";

	record Employee(UUID id, String firstName, String lastName, String email, String phone, UUID typeId, boolean archived) {
	}

	record Draft(@NotBlank(message = "Le prénom est obligatoire.") String firstName,
			@NotBlank(message = "Le nom est obligatoire.") String lastName,
			@NotBlank(message = "L’e-mail est obligatoire.") @Email(message = "Adresse e-mail invalide.") String email,
			String phone, @NotNull(message = "Le type est obligatoire.") UUID typeId) {

		Draft {
			firstName = firstName == null ? null : firstName.strip();
			lastName = lastName == null ? null : lastName.strip();
			email = email == null ? null : Accounts.normalize(email);
			phone = phone == null ? "" : phone.strip();
		}
	}

	private final JdbcClient db;
	private final Directory directory;
	private final Accounts accounts;
	private final Clock clock;

	EmployeeController(JdbcClient db, Directory directory, Accounts accounts, Clock clock) {
		this.db = db;
		this.directory = directory;
		this.accounts = accounts;
		this.clock = clock;
	}

	@GetMapping
	List<Employee> list(@AuthenticationPrincipal CurrentUser me) {
		return db.sql("SELECT" + COLUMNS + " FROM salarie WHERE id_entreprise = ? ORDER BY nom, prenom")
			.param(me.companyId())
			.query(Employee.class)
			.list();
	}

	@PostMapping
	@Transactional
	public Employee create(@AuthenticationPrincipal CurrentUser me, @Valid @RequestBody Draft body) {
		accounts.checkEmailFree(body.email(), null);
		lockType(me, body.typeId());
		Employee saved = db.sql("INSERT INTO salarie (prenom, nom, email, telephone, id_type, id_entreprise) VALUES (?, ?, ?, ?, ?, ?) RETURNING" + COLUMNS)
			.params(body.firstName(), body.lastName(), body.email(), body.phone(), body.typeId(), me.companyId())
			.query(Employee.class)
			.single();
		accounts.create(me.companyId(), saved.id(), body.firstName(), body.lastName(), body.email());
		return saved;
	}

	@PutMapping("/{id}")
	@Transactional
	public Employee update(@AuthenticationPrincipal CurrentUser me, @PathVariable UUID id, @Valid @RequestBody Draft body) {
		directory.lockActiveEmployees(me.companyId(), List.of(id));
		accounts.checkEmailFree(body.email(), id);
		lockType(me, body.typeId());
		accounts.update(me.companyId(), id, body.firstName(), body.lastName(), body.email());
		return db.sql("UPDATE salarie SET prenom = ?, nom = ?, email = ?, telephone = ?, id_type = ? WHERE id_salarie = ? RETURNING" + COLUMNS)
			.params(body.firstName(), body.lastName(), body.email(), body.phone(), body.typeId(), id)
			.query(Employee.class)
			.single();
	}

	/** Archive : l'accès et le planning à venir disparaissent, l'historique reste. */
	@DeleteMapping("/{id}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@Transactional
	public void delete(@AuthenticationPrincipal CurrentUser me, @PathVariable UUID id) {
		directory.lockActiveEmployees(me.companyId(), List.of(id));
		db.sql("UPDATE salarie SET archive = true WHERE id_salarie = ?").param(id).update();
		db.sql("DELETE FROM creneau WHERE id_salarie = ? AND date >= ?").params(id, LocalDate.now(clock)).update();
		db.sql("""
				DELETE FROM proposition p USING mission m
				WHERE m.id_mission = p.id_mission AND p.id_salarie = ? AND m.statut = 'OPEN' AND p.statut <> 'CONFIRMED'""")
			.param(id)
			.update();
		accounts.delete(id);
	}

	private void lockType(CurrentUser me, UUID typeId) {
		db.sql("SELECT id_type FROM type_salarie WHERE id_type = ? AND id_entreprise = ? FOR SHARE")
			.params(typeId, me.companyId())
			.query(UUID.class)
			.optional()
			.orElseThrow(ApiException::notFound);
	}
}
