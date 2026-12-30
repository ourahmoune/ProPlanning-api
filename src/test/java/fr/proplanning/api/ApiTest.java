package fr.proplanning.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Pattern;

import javax.sql.DataSource;

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.simple.JdbcClient;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Parcours complets par HTTP, sur un vrai PostgreSQL. Chaque test crée sa propre entreprise. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ExtendWith(OutputCaptureExtension.class)
class ApiTest {

	@TestConfiguration
	static class Database {

		@Bean(destroyMethod = "close")
		EmbeddedPostgres postgres() throws IOException {
			return EmbeddedPostgres.start();
		}

		@Bean
		DataSource dataSource(EmbeddedPostgres postgres) {
			return postgres.getPostgresDatabase();
		}
	}

	record Result(int status, JsonNode body) {

		String text(String field) {
			return body.get(field).asString();
		}

		Result ok() {
			assertThat(status).as("%s", body).isBetween(200, 299);
			return this;
		}

		void fails(int expected, String message) {
			assertThat(status).as("%s", body).isEqualTo(expected);
			assertThat(text("message")).contains(message);
		}
	}

	private static final HttpClient HTTP = HttpClient.newHttpClient();
	private static final JsonMapper JSON = new JsonMapper();

	@LocalServerPort
	int port;
	@Autowired
	JdbcClient db;

	final String day = LocalDate.now().plusDays(40).toString();
	String manager;
	String type;
	String site;

	@BeforeEach
	void company() {
		manager = register();
		type = call(manager, "POST", "/employee-types", Map.of("name", "Agent")).ok().text("id");
		site = site(manager, "Entrepôt");
	}

	@Test
	void refuseLesChevauchementsYComprisDeNuit() {
		String employee = employee("Camille");
		shift(employee, site, day, "22:00", "06:00").ok();
		String next = LocalDate.parse(day).plusDays(1).toString();
		shift(employee, site, next, "05:00", "10:00").fails(409, "Camille Test travaille déjà le");
		var ok = shift(employee, site, next, "06:00", "10:00").ok();
		assertThat(ok.text("startTime")).isEqualTo("06:00");
		assertThat(ok.text("date")).isEqualTo(next);
		shift(employee, site, day, "08:00", "08:00").fails(400, "différents");
		// Déplacer un créneau sur lui-même ne doit pas être vu comme un conflit.
		call(manager, "PUT", "/shifts/" + ok.text("id"), shiftBody(employee, site, next, "07:00", "11:00")).ok();
	}

	@Test
	void refuseLesChevauchementsSimultanes() {
		String employee = employee("Camille");
		var requests = new ArrayList<CompletableFuture<Result>>();
		for (int i = 0; i < 8; i++) {
			requests.add(CompletableFuture.supplyAsync(() -> shift(employee, site, day, "08:00", "16:00")));
		}
		var statuses = requests.stream().map(r -> r.join().status()).sorted().toList();
		assertThat(statuses).containsExactly(200, 409, 409, 409, 409, 409, 409, 409);
	}

	@Test
	void previentLesSalariesDeChaqueChangement() throws InterruptedException {
		String camille = employee("Camille");
		String yanis = employee("Yanis");
		String id = shift(camille, site, day, "08:00", "16:00").ok().text("id");
		call(manager, "PUT", "/shifts/" + id, shiftBody(yanis, site, day, "08:00", "16:00")).ok();
		call(manager, "DELETE", "/shifts/" + id, null).ok();
		JsonNode log = mailLog(4);
		var changes = new ArrayList<String>();
		log.forEach(m -> changes.add(0, m.get("body").asString().split("\n")[0] + m.get("body").asString().split("\n")[2].split(" ")[0]));
		assertThat(changes).containsExactly("Bonjour Camille,Ajout", "Bonjour Camille,Suppression", "Bonjour Yanis,Ajout", "Bonjour Yanis,Suppression");
		assertThat(log.toString()).contains("08:00–16:00").doesNotContain("activation");

		call(manager, "PUT", "/mail-templates/PLANNING_CHANGE", Map.of("enabled", false, "subject", "a", "body", "b")).ok();
		shift(camille, site, day, "08:00", "16:00").ok();
		Thread.sleep(300);
		assertThat(call(manager, "GET", "/mail-log", null).body()).hasSize(4);
	}

	@Test
	void uneMissionEntreAuPlanningApresConfirmation(CapturedOutput output) throws InterruptedException {
		String camille = employee("Camille");
		String camilleToken = activate(output, "Camille");
		String sarah = employee("Sarah");
		String sarahToken = activate(output, "Sarah");
		String yanis = employee("Yanis");
		String yanisToken = activate(output, "Yanis");
		String mission = mission(1, camille, sarah);

		confirm(mission, camille).fails(400, "disponibles");
		call(yanisToken, "POST", "/missions/" + mission + "/response", Map.of("available", true)).fails(404, "introuvable");
		var answer = call(camilleToken, "POST", "/missions/" + mission + "/response", Map.of("available", true)).ok();
		assertThat(answer.body().get("proposals")).hasSize(1);
		call(sarahToken, "POST", "/missions/" + mission + "/response", Map.of("available", true)).ok();
		assertThat(shifts(camilleToken)).isEmpty();
		confirm(mission, camille, sarah).fails(400, "reste que 1");

		var done = confirm(mission, camille).ok();
		assertThat(done.text("status")).isEqualTo("FILLED");
		assertThat(done.body().get("proposals").toString()).contains("CONFIRMED", "NOT_RETAINED");
		assertThat(shifts(camilleToken)).hasSize(1);
		assertThat(shifts(sarahToken)).isEmpty();
		assertThat(call(yanisToken, "GET", "/missions", null).body()).isEmpty();
		call(sarahToken, "POST", "/missions/" + mission + "/response", Map.of("available", true)).fails(409, "terminée");
	}

	@Test
	void refuseDeConfirmerUnSalarieDejaOccupe(CapturedOutput output) throws InterruptedException {
		String camille = employee("Camille");
		String token = activate(output, "Camille");
		String mission = mission(2, camille);
		call(token, "POST", "/missions/" + mission + "/response", Map.of("available", true)).ok();
		shift(camille, site, day, "07:00", "09:00").ok();
		confirm(mission, camille).fails(409, "travaille déjà");
		assertThat(call(manager, "GET", "/missions", null).body().toString()).contains("AVAILABLE").doesNotContain("CONFIRMED");
		assertThat(call(manager, "POST", "/missions/" + mission + "/close", Map.of()).ok().text("status")).isEqualTo("CLOSED");
	}

	@Test
	void limiteLeSalarieASesDonnees(CapturedOutput output) throws InterruptedException {
		String camille = employee("Camille");
		String token = activate(output, "Camille");
		String yanis = employee("Yanis");
		shift(camille, site, day, "08:00", "16:00").ok();
		shift(yanis, site, day, "08:00", "16:00").ok();
		var mine = call(token, "GET", "/shifts?from=" + day + "&to=" + day + "&employeeId=" + yanis, null).ok().body();
		assertThat(mine).hasSize(1);
		assertThat(mine.get(0).get("employeeId").asString()).isEqualTo(camille);
		for (String path : List.of("/employees", "/employee-types", "/mail-log", "/mail-templates")) {
			call(token, "GET", path, null).fails(403, "accès");
		}
		call(token, "POST", "/shifts", shiftBody(camille, site, day, "18:00", "19:00")).fails(403, "accès");
		call(manager, "DELETE", "/employees/" + camille, null).ok();
		call(token, "GET", "/sites", null).fails(401, "Session");
	}

	@Test
	void isoleLesEntreprises() {
		String camille = employee("Camille");
		String shift = shift(camille, site, day, "08:00", "16:00").ok().text("id");
		String mission = mission(1, camille);
		String other = register();
		String otherSite = site(other, "Ailleurs");
		for (String path : List.of("/employees", "/employee-types", "/shifts?from=" + day + "&to=" + day, "/missions", "/mail-log")) {
			assertThat(call(other, "GET", path, null).ok().body()).as(path).isEmpty();
		}
		call(other, "POST", "/shifts", shiftBody(camille, otherSite, day, "18:00", "19:00")).fails(404, "introuvable");
		shift(camille, otherSite, day, "18:00", "19:00").fails(404, "introuvable");
		call(other, "PUT", "/shifts/" + shift, shiftBody(camille, site, day, "18:00", "19:00")).fails(404, "introuvable");
		for (String path : List.of("/shifts/" + shift, "/employees/" + camille, "/sites/" + site, "/employee-types/" + type)) {
			call(other, "DELETE", path, null).fails(404, "introuvable");
		}
		call(other, "POST", "/missions/" + mission + "/close", Map.of()).fails(404, "introuvable");
		call(other, "POST", "/employees", employeeBody("Intrus", type, mail())).fails(404, "introuvable");
	}

	@Test
	void archiveSansPerdreLHistorique() {
		String camille = employee("Camille");
		String past = LocalDate.now().minusDays(10).toString();
		shift(camille, site, past, "08:00", "16:00").ok();
		shift(camille, site, day, "08:00", "16:00").ok();
		call(manager, "DELETE", "/sites/" + site, null).fails(409, "Des créneaux");
		call(manager, "DELETE", "/employee-types/" + type, null).fails(409, "encore attribué");
		call(manager, "DELETE", "/employees/" + camille, null).ok();
		var kept = call(manager, "GET", "/shifts?from=" + past + "&to=" + day, null).ok().body();
		assertThat(kept).hasSize(1);
		assertThat(kept.get(0).get("date").asString()).isEqualTo(past);
		assertThat(call(manager, "GET", "/employees", null).body().get(0).get("archived").asBoolean()).isTrue();
		call(manager, "DELETE", "/sites/" + site, null).ok();
		shift(employee("Yanis"), site, day, "08:00", "16:00").fails(409, "supprimé");
	}

	@Test
	void gereLesComptes(CapturedOutput output) throws InterruptedException {
		String email = mail();
		call(manager, "POST", "/employees", employeeBody("Nora", type, email.toUpperCase())).ok();
		call(manager, "POST", "/employees", employeeBody("Nora", type, email)).fails(409, "déjà utilisée");
		login(email, "motdepasse").fails(401, "incorrect");
		String link = invitation(output, "Nora");
		call(null, "POST", "/auth/activate", Map.of("token", link, "password", "court")).fails(400, "8 caractères");
		call(null, "POST", "/auth/activate", Map.of("token", link, "password", "motdepasse")).ok();
		call(null, "POST", "/auth/activate", Map.of("token", link, "password", "motdepasse")).fails(400, "invalide ou a expiré");
		String token = login(email, "motdepasse").ok().text("token");
		login(email, "autrechose").fails(401, "incorrect");
		call(token, "POST", "/auth/logout", Map.of()).ok();
		call(token, "GET", "/sites", null).fails(401, "Session");
		call(null, "GET", "/employees", null).fails(401, "Session");
		assertThat(db.sql("SELECT count(*) FROM utilisateur WHERE mot_de_passe_hash = 'motdepasse'").query(Long.class).single()).isZero();
	}

	@Test
	void repondClairementAuxRequetesInvalides() {
		call(manager, "POST", "/shifts", Map.of("date", "demain")).fails(400, "invalide");
		call(manager, "GET", "/shifts", null).fails(400, "invalide");
		call(manager, "DELETE", "/shifts/abc", null).fails(400, "invalide");
		call(manager, "GET", "/inconnu", null).fails(404, "introuvable");
		call(manager, "POST", "/employee-types", Map.of("name", "agent")).fails(409, "existe déjà");
	}

	// --- Outils

	Result call(String token, String method, String path, Object body) {
		try {
			var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api" + path))
				.header("Content-Type", "application/json")
				.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body)));
			if (token != null) {
				request.header("Authorization", "Bearer " + token);
			}
			var response = HTTP.send(request.build(), HttpResponse.BodyHandlers.ofString());
			return new Result(response.statusCode(), response.body().isEmpty() ? null : JSON.readTree(response.body()));
		}
		catch (IOException | InterruptedException e) {
			throw new IllegalStateException(e);
		}
	}

	String mail() {
		return "u" + UUID.randomUUID().toString().substring(0, 12) + "@test.fr";
	}

	String register() {
		return call(null, "POST", "/auth/register",
				Map.of("companyName", "Société", "firstName", "Alex", "lastName", "Durand", "email", mail(), "password", "motdepasse"))
			.ok()
			.text("token");
	}

	Result login(String email, String password) {
		return call(null, "POST", "/auth/login", Map.of("email", email, "password", password));
	}

	String site(String token, String name) {
		return call(token, "POST", "/sites", Map.of("name", name, "address", "", "color", "#123456")).ok().text("id");
	}

	Map<String, Object> employeeBody(String firstName, String typeId, String email) {
		return Map.of("firstName", firstName, "lastName", "Test", "email", email, "phone", "", "typeId", typeId);
	}

	String employee(String firstName) {
		return call(manager, "POST", "/employees", employeeBody(firstName, type, mail())).ok().text("id");
	}

	Map<String, Object> shiftBody(String employee, String siteId, String date, String start, String end) {
		return Map.of("employeeId", employee, "siteId", siteId, "date", date, "startTime", start, "endTime", end, "note", "");
	}

	Result shift(String employee, String siteId, String date, String start, String end) {
		return call(manager, "POST", "/shifts", shiftBody(employee, siteId, date, start, end));
	}

	JsonNode shifts(String token) {
		return call(token, "GET", "/shifts?from=" + day + "&to=" + day, null).ok().body();
	}

	String mission(int slots, String... employees) {
		return call(manager, "POST", "/missions",
				Map.of("siteId", site, "date", day, "startTime", "08:00", "endTime", "12:00", "note", "", "slots", slots, "employeeIds", List.of(employees)))
			.ok()
			.text("id");
	}

	Result confirm(String mission, String... employees) {
		return call(manager, "POST", "/missions/" + mission + "/confirm", Map.of("employeeIds", List.of(employees)));
	}

	/** Sans SMTP, l'invitation est écrite dans la console : on y lit le lien. */
	String invitation(CapturedOutput output, String firstName) throws InterruptedException {
		var link = Pattern.compile("Bonjour " + firstName + ",[^#]*activation#(\\S+)");
		for (int i = 0; i < 100; i++) {
			var found = link.matcher(output.getOut());
			if (found.find()) {
				return found.group(1);
			}
			Thread.sleep(50);
		}
		throw new AssertionError("Invitation absente");
	}

	String activate(CapturedOutput output, String firstName) throws InterruptedException {
		return call(null, "POST", "/auth/activate", Map.of("token", invitation(output, firstName), "password", "motdepasse")).ok().text("token");
	}

	JsonNode mailLog(int expected) throws InterruptedException {
		JsonNode log = null;
		for (int i = 0; i < 100; i++) {
			log = call(manager, "GET", "/mail-log", null).ok().body();
			if (log.size() >= expected) {
				break;
			}
			Thread.sleep(50);
		}
		assertThat(log).hasSize(expected);
		return log;
	}
}
