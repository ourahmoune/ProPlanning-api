package fr.proplanning.api.auth;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import fr.proplanning.api.auth.AuthController.Activation;
import fr.proplanning.api.auth.AuthController.AuthResponse;
import fr.proplanning.api.auth.AuthController.Login;
import fr.proplanning.api.auth.AuthController.Registration;
import fr.proplanning.api.auth.AuthController.User;
import fr.proplanning.api.common.ApiException;
import fr.proplanning.api.mail.MailService;
import fr.proplanning.api.security.Tokens;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class AuthService {

	private record Credentials(UUID id, String hash) {
	}

	private final JdbcClient db;
	private final PasswordEncoder encoder;
	private final Accounts accounts;
	private final MailService mails;
	/** Comparé quand le compte n'existe pas, pour que la durée de réponse ne le révèle pas. */
	private final String decoy;

	AuthService(JdbcClient db, PasswordEncoder encoder, Accounts accounts, MailService mails) {
		this.db = db;
		this.encoder = encoder;
		this.accounts = accounts;
		this.mails = mails;
		this.decoy = encoder.encode(Tokens.create());
	}

	@Transactional
	AuthResponse login(Login body) {
		var found = db.sql("SELECT id_utilisateur AS id, mot_de_passe_hash AS hash FROM utilisateur WHERE email = ?")
			.param(Accounts.normalize(body.email()))
			.query(Credentials.class)
			.optional()
			.filter(c -> c.hash() != null);
		boolean ok = encoder.matches(body.password(), found.map(Credentials::hash).orElse(decoy));
		if (!ok || found.isEmpty()) {
			throw ApiException.unauthorized("E-mail ou mot de passe incorrect.");
		}
		return open(found.get().id());
	}

	@Transactional
	AuthResponse register(Registration body) {
		String email = Accounts.normalize(body.email());
		accounts.checkEmailFree(email, null);
		UUID company = db.sql("INSERT INTO entreprise (nom) VALUES (?) RETURNING id_entreprise")
			.param(body.companyName().strip())
			.query(UUID.class)
			.single();
		mails.createDefaultTemplates(company);
		UUID user = db.sql("""
				INSERT INTO utilisateur (id_entreprise, nom, prenom, email, mot_de_passe_hash, role)
				VALUES (?, ?, ?, ?, ?, 'MANAGER') RETURNING id_utilisateur""")
			.params(company, body.lastName().strip(), body.firstName().strip(), email, encode(body.password()))
			.query(UUID.class)
			.single();
		return open(user);
	}

	@Transactional
	AuthResponse activate(Activation body) {
		UUID user = db.sql("""
				UPDATE utilisateur SET mot_de_passe_hash = ?, invitation_hash = NULL, invitation_expire = NULL
				WHERE invitation_hash = ? AND invitation_expire > now() RETURNING id_utilisateur""")
			.params(encode(body.password()), Tokens.hash(body.token()))
			.query(UUID.class)
			.optional()
			.orElseThrow(() -> ApiException.invalid("Ce lien d’invitation est invalide ou a expiré. Contactez votre responsable."));
		return open(user);
	}

	void logout(String token) {
		db.sql("DELETE FROM session_connexion WHERE jeton_hash = ?").param(Tokens.hash(token)).update();
	}

	private AuthResponse open(UUID userId) {
		db.sql("DELETE FROM session_connexion WHERE id_utilisateur = ? AND expire_le <= now()").param(userId).update();
		String token = Tokens.create();
		db.sql("INSERT INTO session_connexion (jeton_hash, id_utilisateur, expire_le) VALUES (?, ?, now() + interval '7 days')")
			.params(Tokens.hash(token), userId)
			.update();
		User user = db.sql("""
				SELECT u.id_utilisateur AS id, u.role, u.prenom AS first_name, u.nom AS last_name, u.email,
				       e.nom AS company_name, u.id_salarie AS employee_id
				FROM utilisateur u JOIN entreprise e USING (id_entreprise) WHERE u.id_utilisateur = ?""")
			.param(userId)
			.query(User.class)
			.single();
		return new AuthResponse(token, user);
	}

	private String encode(String password) {
		if (password.getBytes(StandardCharsets.UTF_8).length > 72) { // limite de BCrypt
			throw ApiException.invalid("Le mot de passe est trop long (72 caractères maximum).");
		}
		return encoder.encode(password);
	}
}
