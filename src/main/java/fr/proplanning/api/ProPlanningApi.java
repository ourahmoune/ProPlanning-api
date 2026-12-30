package fr.proplanning.api;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableAsync;

@SpringBootApplication
@EnableAsync
public class ProPlanningApi {

	public static void main(String[] args) {
		SpringApplication.run(ProPlanningApi.class, args);
	}
}
