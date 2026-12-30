package fr.proplanning.api.mail;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import fr.proplanning.api.common.TimeSlot;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/** Prépare les e-mails. MailSender les envoie une fois la transaction validée. */
@Service
public class MailService {

	public static final String PLANNING_CHANGE = "PLANNING_CHANGE";
	public static final String MISSION_PROPOSAL = "MISSION_PROPOSAL";

	private static final Pattern VARIABLE = Pattern.compile("\\{\\{\\s*(\\w+)\\s*}}");

	private record Data(String subject, String body, String firstName, String lastName, String email, String company, String site) {
	}

	private final JdbcClient db;
	private final ApplicationEventPublisher events;
	private final String frontUrl;

	MailService(JdbcClient db, ApplicationEventPublisher events, @Value("${app.front-url}") String frontUrl) {
		this.db = db;
		this.events = events;
		this.frontUrl = frontUrl;
	}

	/** N'envoie rien si le modèle est désactivé ou le salarié archivé. */
	public void notifyEmployee(String event, UUID companyId, UUID employeeId, UUID siteId, TimeSlot slot, String change) {
		db.sql("""
				SELECT m.objet AS subject, m.message AS body, s.prenom AS first_name, s.nom AS last_name, s.email,
				       e.nom AS company, t.nom AS site
				FROM modele_mail m JOIN entreprise e USING (id_entreprise)
				JOIN salarie s USING (id_entreprise) JOIN site t USING (id_entreprise)
				WHERE id_entreprise = ? AND m.evenement = ? AND m.actif AND s.id_salarie = ? AND NOT s.archive AND t.id_site = ?""")
			.params(companyId, event, employeeId, siteId)
			.query(Data.class)
			.optional()
			.ifPresent(d -> {
				var values = Map.of("prenom", d.firstName(), "nom", d.lastName(), "entreprise", d.company(), "changement", change,
						"site", d.site(), "date", slot.longDate(), "horaire", slot.hours());
				events.publishEvent(new Mail(companyId, d.email(), render(d.subject(), values), render(d.body(), values), true));
			});
	}

	public void sendInvitation(UUID companyId, String firstName, String email, String token) {
		String company = db.sql("SELECT nom FROM entreprise WHERE id_entreprise = ?").param(companyId).query(String.class).single();
		String body = """
				Bonjour %s,

				%s vous donne accès à votre planning sur ProPlanning.
				Choisissez votre mot de passe (lien valable 7 jours) :

				%s/activation#%s
				""".formatted(firstName, company, frontUrl, token);
		// Contient un lien d'accès : ne doit pas apparaître dans l'historique lu par le responsable.
		events.publishEvent(new Mail(companyId, email, "Votre accès au planning de " + company, body, false));
	}

	public void createDefaultTemplates(UUID companyId) {
		String footer = "\n\nSite : {{site}}\nDate : {{date}}\nHoraire : {{horaire}}\n\n%s\n\n{{entreprise}}";
		insertTemplate(companyId, PLANNING_CHANGE, "Votre planning a changé : {{date}}",
				"Bonjour {{prenom}},\n\n{{changement}} dans votre planning :"
						+ footer.formatted("Consultez votre planning complet sur ProPlanning."));
		insertTemplate(companyId, MISSION_PROPOSAL, "Mission proposée le {{date}}",
				"Bonjour {{prenom}},\n\nUne mission vous est proposée :"
						+ footer.formatted("Indiquez votre disponibilité sur ProPlanning."));
	}

	private void insertTemplate(UUID companyId, String event, String subject, String body) {
		db.sql("INSERT INTO modele_mail (id_entreprise, evenement, objet, message) VALUES (?, ?, ?, ?)")
			.params(List.of(companyId, event, subject, body))
			.update();
	}

	/** Une variable inconnue reste visible telle quelle, comme dans l'aperçu du front. */
	static String render(String text, Map<String, String> values) {
		return VARIABLE.matcher(text)
			.replaceAll(m -> Matcher.quoteReplacement(values.getOrDefault(m.group(1), m.group())));
	}
}
