package fr.proplanning.api.mission;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

import com.fasterxml.jackson.annotation.JsonFormat;

import fr.proplanning.api.common.ApiException;
import fr.proplanning.api.common.TimeSlot;
import fr.proplanning.api.directory.Directory;
import fr.proplanning.api.mail.MailService;
import fr.proplanning.api.planning.ShiftService;
import fr.proplanning.api.security.CurrentUser;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class MissionService {

	record Proposal(UUID employeeId, String status) {
	}

	record Mission(UUID id, UUID siteId, LocalDate date, @JsonFormat(pattern = "HH:mm") LocalTime startTime,
			@JsonFormat(pattern = "HH:mm") LocalTime endTime, String note, int slots, String status, List<Proposal> proposals) {
	}

	record Draft(@NotNull(message = "Le site est obligatoire.") UUID siteId, @NotNull(message = "La date est obligatoire.") LocalDate date,
			@NotNull(message = "L’heure de début est obligatoire.") @JsonFormat(pattern = "HH:mm") LocalTime startTime,
			@NotNull(message = "L’heure de fin est obligatoire.") @JsonFormat(pattern = "HH:mm") LocalTime endTime, String note,
			@Min(value = 1, message = "Le nombre de postes doit être au moins 1.") int slots,
			@NotEmpty(message = "Choisissez au moins un salarié.") List<@NotNull(message = "Salarié invalide.") UUID> employeeIds) {
	}

	private record MissionRow(UUID id, UUID siteId, LocalDate date, LocalTime startTime, LocalTime endTime, String note, int slots, String status) {
	}

	private record ProposalRow(UUID missionId, UUID employeeId, String status) {
	}

	private final JdbcClient db;
	private final Directory directory;
	private final ShiftService shifts;
	private final MailService mails;
	private final Clock clock;

	MissionService(JdbcClient db, Directory directory, ShiftService shifts, MailService mails, Clock clock) {
		this.db = db;
		this.directory = directory;
		this.shifts = shifts;
		this.mails = mails;
		this.clock = clock;
	}

	@Transactional(readOnly = true)
	List<Mission> list(CurrentUser me) {
		return load(me, null);
	}

	@Transactional
	Mission create(CurrentUser me, Draft draft) {
		var slot = new TimeSlot(draft.date(), draft.startTime(), draft.endTime());
		if (draft.date().isBefore(LocalDate.now(clock))) {
			throw ApiException.invalid("La date de la mission est déjà passée.");
		}
		List<UUID> recipients = draft.employeeIds().stream().distinct().toList();
		directory.lockActiveSite(me.companyId(), draft.siteId());
		directory.lockActiveEmployees(me.companyId(), recipients);
		UUID id = db.sql("""
				INSERT INTO mission (id_entreprise, id_site, date, heure_debut, heure_fin, nb_postes, note)
				VALUES (?, ?, ?, ?, ?, ?, ?) RETURNING id_mission""")
			.params(me.companyId(), draft.siteId(), draft.date(), draft.startTime(), draft.endTime(), draft.slots(),
					draft.note() == null ? "" : draft.note().strip())
			.query(UUID.class)
			.single();
		for (UUID employee : recipients) {
			db.sql("INSERT INTO proposition (id_mission, id_salarie, id_entreprise) VALUES (?, ?, ?)")
				.params(id, employee, me.companyId())
				.update();
			mails.notifyEmployee(MailService.MISSION_PROPOSAL, me.companyId(), employee, draft.siteId(), slot, "Proposition");
		}
		return get(me, id);
	}

	@Transactional
	Mission respond(CurrentUser me, UUID id, boolean available) {
		// Réponse 404 à un salarié non destinataire, même si la mission existe.
		db.sql("SELECT statut FROM proposition WHERE id_mission = ? AND id_salarie = ?")
			.params(id, me.employeeId())
			.query(String.class)
			.optional()
			.orElseThrow(ApiException::notFound);
		lockOpen(me, id);
		int updated = db.sql("UPDATE proposition SET statut = ? WHERE id_mission = ? AND id_salarie = ? AND statut <> 'CONFIRMED'")
			.params(available ? "AVAILABLE" : "UNAVAILABLE", id, me.employeeId())
			.update();
		if (updated == 0) {
			throw ApiException.conflict("Cette mission est déjà dans votre planning. Contactez votre responsable.");
		}
		return get(me, id);
	}

	@Transactional
	Mission confirm(CurrentUser me, UUID id, List<UUID> employeeIds) {
		lockOpen(me, id);
		Mission mission = get(me, id);
		List<UUID> chosen = employeeIds.stream().distinct().sorted().toList();
		var available = mission.proposals().stream().filter(p -> p.status().equals("AVAILABLE")).map(Proposal::employeeId).toList();
		if (!available.containsAll(chosen)) {
			throw ApiException.invalid("Choisissez des salariés disponibles.");
		}
		long left = mission.slots() - mission.proposals().stream().filter(p -> p.status().equals("CONFIRMED")).count();
		if (chosen.size() > left) {
			throw ApiException.invalid("Il ne reste que %d poste(s) à pourvoir.".formatted(left));
		}
		for (UUID employee : chosen) {
			shifts.create(me, new ShiftService.Draft(employee, mission.siteId(), mission.date(), mission.startTime(), mission.endTime(), mission.note()));
			db.sql("UPDATE proposition SET statut = 'CONFIRMED' WHERE id_mission = ? AND id_salarie = ?").params(id, employee).update();
		}
		if (chosen.size() == left) {
			finish(id, "FILLED");
		}
		return get(me, id);
	}

	@Transactional
	Mission close(CurrentUser me, UUID id) {
		lockOpen(me, id);
		finish(id, "CLOSED");
		return get(me, id);
	}

	private void finish(UUID id, String status) {
		db.sql("UPDATE mission SET statut = ? WHERE id_mission = ?").params(status, id).update();
		db.sql("UPDATE proposition SET statut = 'NOT_RETAINED' WHERE id_mission = ? AND statut IN ('PENDING', 'AVAILABLE')").param(id).update();
	}

	/** Une seule réponse, confirmation ou clôture à la fois par mission. */
	private void lockOpen(CurrentUser me, UUID id) {
		String status = db.sql("SELECT statut FROM mission WHERE id_mission = ? AND id_entreprise = ? FOR UPDATE")
			.params(id, me.companyId())
			.query(String.class)
			.optional()
			.orElseThrow(ApiException::notFound);
		if (!status.equals("OPEN")) {
			throw ApiException.conflict("Cette mission est terminée.");
		}
	}

	private Mission get(CurrentUser me, UUID id) {
		return load(me, id).stream().findFirst().orElseThrow(ApiException::notFound);
	}

	/** Un salarié ne reçoit que les missions qui lui sont proposées, avec sa seule proposition. */
	private List<Mission> load(CurrentUser me, UUID id) {
		UUID onlyEmployee = me.isEmployee() ? me.employeeId() : null;
		var proposals = db.sql("""
				SELECT p.id_mission AS mission_id, p.id_salarie AS employee_id, p.statut AS status
				FROM proposition p JOIN salarie s USING (id_salarie)
				WHERE p.id_entreprise = :company AND (:id::uuid IS NULL OR p.id_mission = :id::uuid)
				AND (:employee::uuid IS NULL OR id_salarie = :employee::uuid) ORDER BY s.nom, s.prenom""")
			.param("company", me.companyId())
			.param("id", id)
			.param("employee", onlyEmployee)
			.query(ProposalRow.class)
			.stream()
			.collect(Collectors.groupingBy(ProposalRow::missionId,
					Collectors.mapping(p -> new Proposal(p.employeeId(), p.status()), Collectors.toList())));
		return db.sql("""
				SELECT id_mission AS id, id_site AS site_id, date, heure_debut AS start_time, heure_fin AS end_time, note,
				       nb_postes AS slots, statut AS status
				FROM mission WHERE id_entreprise = :company AND (:id::uuid IS NULL OR id_mission = :id::uuid) ORDER BY date, heure_debut""")
			.param("company", me.companyId())
			.param("id", id)
			.query(MissionRow.class)
			.stream()
			.filter(m -> onlyEmployee == null || proposals.containsKey(m.id()))
			.map(m -> new Mission(m.id(), m.siteId(), m.date(), m.startTime(), m.endTime(), m.note(), m.slots(), m.status(),
					proposals.getOrDefault(m.id(), List.of())))
			.toList();
	}
}
