package fr.proplanning.api.auth;

import java.util.Locale;
import java.util.UUID;

import fr.proplanning.api.common.ApiException;
import fr.proplanning.api.mail.MailService;
import fr.proplanning.api.security.Tokens;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/** Comptes de connexion des salariés, tenus à jour avec leur fiche. */
@Service
public class Accounts {

	private final JdbcClient db;
	private final MailService mails;

	Accounts(JdbcClient db, MailService mails) {
		this.db = db;
		this.mails = mails;
	}

	public static String normalize(String email) {
		return email.strip().toLowerCase(Locale.ROOT);
	}

	public void checkEmailFree(String email, UUID ignoredEmployeeId) {
		boolean taken = db.sql("SELECT EXISTS (SELECT 1 FROM utilisateur WHERE email = ? AND id_salarie IS DISTINCT FROM ?::uuid)")
			.params(email, ignoredEmployeeId)
			.query(Boolean.class)
			.single();
		if (taken) {
			throw ApiException.conflict("Cette adresse e-mail est déjà utilisée.");
		}
	}

	public void create(UUID companyId, UUID employeeId, String firstName, String lastName, String email) {
		db.sql("INSERT INTO utilisateur (id_entreprise, id_salarie, prenom, nom, email, role) VALUES (?, ?, ?, ?, ?, 'EMPLOYEE')")
			.params(companyId, employeeId, firstName, lastName, email)
			.update();
		invite(companyId, employeeId, firstName, email);
	}

	/** Un salarié qui n'a pas encore choisi son mot de passe est réinvité si son adresse change. */
	public void update(UUID companyId, UUID employeeId, String firstName, String lastName, String email) {
		boolean reinvite = db.sql("SELECT mot_de_passe_hash IS NULL AND email <> ? FROM utilisateur WHERE id_salarie = ?")
			.params(email, employeeId)
			.query(Boolean.class)
			.single();
		db.sql("UPDATE utilisateur SET prenom = ?, nom = ?, email = ? WHERE id_salarie = ?")
			.params(firstName, lastName, email, employeeId)
			.update();
		if (reinvite) {
			invite(companyId, employeeId, firstName, email);
		}
	}

	public void delete(UUID employeeId) {
		db.sql("DELETE FROM utilisateur WHERE id_salarie = ?").param(employeeId).update();
	}

	private void invite(UUID companyId, UUID employeeId, String firstName, String email) {
		String token = Tokens.create();
		db.sql("UPDATE utilisateur SET invitation_hash = ?, invitation_expire = now() + interval '7 days' WHERE id_salarie = ?")
			.params(Tokens.hash(token), employeeId)
			.update();
		mails.sendInvitation(companyId, firstName, email, token);
	}
}
