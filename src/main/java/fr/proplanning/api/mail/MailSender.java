package fr.proplanning.api.mail;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

/** Envoie en arrière-plan, après validation : un serveur SMTP en panne ne bloque pas le planning. */
@Component
class MailSender {

	private static final Logger log = LoggerFactory.getLogger(MailSender.class);

	private final JdbcClient db;
	private final JavaMailSender smtp;
	private final String from;

	MailSender(JdbcClient db, ObjectProvider<JavaMailSender> smtp, @Value("${app.mail-from}") String from) {
		this.db = db;
		this.smtp = smtp.getIfAvailable();
		this.from = from;
	}

	@Async("mailExecutor")
	@TransactionalEventListener
	public void send(Mail mail) {
		try {
			if (smtp == null) {
				log.info("SMTP non configuré, e-mail non envoyé.\nÀ : {}\nObjet : {}\n{}", mail.to(), mail.subject(), mail.body());
			}
			else {
				var message = new SimpleMailMessage();
				message.setFrom(from);
				message.setTo(mail.to());
				message.setSubject(mail.subject().replaceAll("\\R", " "));
				message.setText(mail.body());
				smtp.send(message);
			}
			if (mail.keepInHistory()) {
				db.sql("INSERT INTO mail_envoye (id_entreprise, destinataire, objet, message) VALUES (?, ?, ?, ?)")
					.params(mail.companyId(), mail.to(), mail.subject(), mail.body())
					.update();
			}
		}
		catch (RuntimeException e) {
			log.error("Échec de l'envoi d'un e-mail (entreprise {})", mail.companyId(), e);
		}
	}

	@Configuration
	static class Config {

		/** Un seul fil, pour que les e-mails partent dans l'ordre des changements. */
		@Bean
		ThreadPoolTaskExecutor mailExecutor() {
			var executor = new ThreadPoolTaskExecutor();
			executor.setCorePoolSize(1);
			executor.setMaxPoolSize(1);
			executor.setThreadNamePrefix("mail-");
			executor.setWaitForTasksToCompleteOnShutdown(true);
			executor.setAwaitTerminationSeconds(20);
			return executor;
		}
	}
}
