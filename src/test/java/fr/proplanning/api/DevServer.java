package fr.proplanning.api;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import javax.sql.DataSource;

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;

import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.security.crypto.password.PasswordEncoder;

/** Développement : ./mvnw spring-boot:test-run. PostgreSQL embarqué, données gardées dans .data/. */
public class DevServer {

	public static void main(String[] args) {
		SpringApplication.from(ProPlanningApi::main).with(Config.class).run(args);
	}

	@TestConfiguration
	static class Config {

		@Bean(destroyMethod = "close")
		EmbeddedPostgres postgres() throws IOException {
			Path data = Path.of(".data").toAbsolutePath();
			Files.createDirectories(data);
			return EmbeddedPostgres.builder()
				.setDataDirectory(data.resolve("pg"))
				.setCleanDataDirectory(false)
				.setPort(5433)
				.setServerConfig("listen_addresses", "localhost")
				.start();
		}

		@Bean
		DataSource dataSource(EmbeddedPostgres postgres) {
			return postgres.getPostgresDatabase();
		}

		/** Mêmes comptes de démonstration que le front, seulement si la base est vide. */
		@Bean
		ApplicationRunner demoData(JdbcClient db, DataSource dataSource, PasswordEncoder encoder) {
			return args -> {
				if (db.sql("SELECT count(*) FROM entreprise").query(Long.class).single() == 0) {
					new ResourceDatabasePopulator(false, false, "UTF-8", new ClassPathResource("demo.sql")).execute(dataSource);
					db.sql("UPDATE utilisateur SET mot_de_passe_hash = ?").param(encoder.encode("demo")).update();
				}
			};
		}
	}
}
