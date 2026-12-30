package fr.proplanning.api.planning;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonFormat;

import fr.proplanning.api.common.ApiException;
import fr.proplanning.api.common.TimeSlot;
import fr.proplanning.api.directory.Directory;
import fr.proplanning.api.mail.MailService;
import fr.proplanning.api.security.CurrentUser;

import jakarta.validation.constraints.NotNull;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ShiftService {

	private static final String COLUMNS = """
			\sid_creneau AS id, id_salarie AS employee_id, id_site AS site_id, date, heure_debut AS start_time, heure_fin AS end_time, note""";

	public record Shift(UUID id, UUID employeeId, UUID siteId, LocalDate date, @JsonFormat(pattern = "HH:mm") LocalTime startTime,
			@JsonFormat(pattern = "HH:mm") LocalTime endTime, String note) {

		TimeSlot slot() {
			return new TimeSlot(date, startTime, endTime);
		}
	}

	public record Draft(@NotNull(message = "Le salarié est obligatoire.") UUID employeeId,
			@NotNull(message = "Le site est obligatoire.") UUID siteId, @NotNull(message = "La date est obligatoire.") LocalDate date,
			@NotNull(message = "L’heure de début est obligatoire.") @JsonFormat(pattern = "HH:mm") LocalTime startTime,
			@NotNull(message = "L’heure de fin est obligatoire.") @JsonFormat(pattern = "HH:mm") LocalTime endTime, String note) {

		public Draft {
			note = note == null ? "" : note.strip();
		}
	}

	private record Clash(String employee, String site, LocalDate date, LocalTime startTime, LocalTime endTime) {
	}

	private final JdbcClient db;
	private final Directory directory;
	private final MailService mails;

	ShiftService(JdbcClient db, Directory directory, MailService mails) {
		this.db = db;
		this.directory = directory;
		this.mails = mails;
	}

	/** Un salarié ne voit que ses créneaux, quels que soient les filtres demandés. */
	List<Shift> list(CurrentUser me, LocalDate from, LocalDate to, UUID employeeId, UUID siteId) {
		if (to.isBefore(from) || ChronoUnit.DAYS.between(from, to) > 366) {
			throw ApiException.invalid("Période invalide (un an maximum).");
		}
		return db.sql("SELECT" + COLUMNS + """
				 FROM creneau WHERE id_entreprise = :company AND date BETWEEN :from AND :to
				AND (:employee::uuid IS NULL OR id_salarie = :employee::uuid) AND (:site::uuid IS NULL OR id_site = :site::uuid)
				ORDER BY date, heure_debut""")
			.param("company", me.companyId())
			.param("from", from)
			.param("to", to)
			.param("employee", me.isEmployee() ? me.employeeId() : employeeId)
			.param("site", siteId)
			.query(Shift.class)
			.list();
	}

	/** À appeler dans une transaction ; aussi utilisé pour confirmer une mission. */
	@Transactional
	public Shift create(CurrentUser me, Draft draft) {
		TimeSlot slot = check(me, draft, null);
		Shift saved = db.sql("INSERT INTO creneau (id_salarie, id_site, date, heure_debut, heure_fin, note, id_entreprise) VALUES (?, ?, ?, ?, ?, ?, ?) RETURNING" + COLUMNS)
			.params(draft.employeeId(), draft.siteId(), draft.date(), draft.startTime(), draft.endTime(), draft.note(), me.companyId())
			.query(Shift.class)
			.single();
		notify(me, draft.employeeId(), draft.siteId(), slot, "Ajout");
		return saved;
	}

	@Transactional
	Shift update(CurrentUser me, UUID id, Draft draft) {
		Shift before = find(me, id);
		TimeSlot slot = check(me, draft, before);
		Shift saved = db.sql("UPDATE creneau SET id_salarie = ?, id_site = ?, date = ?, heure_debut = ?, heure_fin = ?, note = ? WHERE id_creneau = ? RETURNING" + COLUMNS)
			.params(draft.employeeId(), draft.siteId(), draft.date(), draft.startTime(), draft.endTime(), draft.note(), id)
			.query(Shift.class)
			.single();
		if (before.employeeId().equals(saved.employeeId())) {
			notify(me, saved.employeeId(), saved.siteId(), slot, "Modification");
		}
		else {
			notify(me, before.employeeId(), before.siteId(), before.slot(), "Suppression");
			notify(me, saved.employeeId(), saved.siteId(), slot, "Ajout");
		}
		return saved;
	}

	@Transactional
	void delete(CurrentUser me, UUID id) {
		Shift shift = find(me, id);
		db.sql("DELETE FROM creneau WHERE id_creneau = ?").param(id).update();
		notify(me, shift.employeeId(), shift.siteId(), shift.slot(), "Suppression");
	}

	private Shift find(CurrentUser me, UUID id) {
		return db.sql("SELECT" + COLUMNS + " FROM creneau WHERE id_creneau = ? AND id_entreprise = ? FOR UPDATE")
			.params(id, me.companyId())
			.query(Shift.class)
			.optional()
			.orElseThrow(ApiException::notFound);
	}

	private TimeSlot check(CurrentUser me, Draft draft, Shift before) {
		var slot = new TimeSlot(draft.date(), draft.startTime(), draft.endTime());
		// Un ancien créneau reste modifiable même si son site a été archivé depuis.
		if (before == null || !before.siteId().equals(draft.siteId())) {
			directory.lockActiveSite(me.companyId(), draft.siteId());
		}
		directory.lockActiveEmployees(me.companyId(), List.of(draft.employeeId()));
		db.sql("""
				SELECT s.prenom || ' ' || s.nom AS employee, t.nom AS site, c.date, c.heure_debut AS start_time, c.heure_fin AS end_time
				FROM creneau c JOIN salarie s USING (id_salarie) JOIN site t USING (id_site)
				WHERE id_salarie = :employee AND (:ignored::uuid IS NULL OR c.id_creneau <> :ignored::uuid)
				AND c.periode && tsrange(:date::date + :start::time,
				    :date::date + :end::time + CASE WHEN :end::time < :start::time THEN interval '1 day' ELSE interval '0' END)
				LIMIT 1""")
			.param("employee", draft.employeeId())
			.param("ignored", before == null ? null : before.id())
			.param("date", draft.date())
			.param("start", draft.startTime())
			.param("end", draft.endTime())
			.query(Clash.class)
			.optional()
			.ifPresent(c -> {
				var other = new TimeSlot(c.date(), c.startTime(), c.endTime());
				throw ApiException.conflict("%s travaille déjà le %s, %s (%s).".formatted(c.employee(), other.longDate(), other.hours(), c.site()));
			});
		return slot;
	}

	private void notify(CurrentUser me, UUID employeeId, UUID siteId, TimeSlot slot, String change) {
		mails.notifyEmployee(MailService.PLANNING_CHANGE, me.companyId(), employeeId, siteId, slot, change);
	}
}
