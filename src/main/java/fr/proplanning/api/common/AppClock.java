package fr.proplanning.api.common;

import java.time.Clock;
import java.time.ZoneId;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
class AppClock {

	/** Fuseau dans lequel « aujourd'hui » est évalué. */
	@Bean
	Clock clock(@Value("${app.zone}") ZoneId zone) {
		return Clock.system(zone);
	}
}
