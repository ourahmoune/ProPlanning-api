package fr.proplanning.api.mail;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import fr.proplanning.api.common.ApiException;
import fr.proplanning.api.security.CurrentUser;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
class MailController {

	record Template(String key, boolean enabled, String subject, String body) {
	}

	record TemplateDraft(boolean enabled, @NotBlank(message = "L’objet est obligatoire.") String subject,
			@NotBlank(message = "Le message est obligatoire.") String body) {
	}

	record LogEntry(UUID id, OffsetDateTime sentAt, String to, String subject, String body) {
	}

	private final JdbcClient db;

	MailController(JdbcClient db) {
		this.db = db;
	}

	@GetMapping("/mail-templates")
	List<Template> templates(@AuthenticationPrincipal CurrentUser me) {
		return db.sql("""
				SELECT evenement AS key, actif AS enabled, objet AS subject, message AS body
				FROM modele_mail WHERE id_entreprise = ? ORDER BY evenement DESC""")
			.param(me.companyId())
			.query(Template.class)
			.list();
	}

	@PutMapping("/mail-templates/{key}")
	Template save(@AuthenticationPrincipal CurrentUser me, @PathVariable String key, @Valid @RequestBody TemplateDraft body) {
		return db.sql("""
				UPDATE modele_mail SET actif = ?, objet = ?, message = ? WHERE id_entreprise = ? AND evenement = ?
				RETURNING evenement AS key, actif AS enabled, objet AS subject, message AS body""")
			.params(body.enabled(), body.subject().strip(), body.body().strip(), me.companyId(), key)
			.query(Template.class)
			.optional()
			.orElseThrow(ApiException::notFound);
	}

	@GetMapping("/mail-log")
	List<LogEntry> log(@AuthenticationPrincipal CurrentUser me) {
		return db.sql("""
				SELECT id_mail AS id, date_envoi AS sent_at, destinataire AS "to", objet AS subject, message AS body
				FROM mail_envoye WHERE id_entreprise = ? ORDER BY date_envoi DESC LIMIT 50""")
			.param(me.companyId())
			.query(LogEntry.class)
			.list();
	}
}
