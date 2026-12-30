package fr.proplanning.api.security;

import java.io.IOException;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

@Configuration
class SecurityConfig {

	@Bean
	SecurityFilterChain api(HttpSecurity http, JdbcClient db) throws Exception {
		return http
			// Pas de cookie : le jeton est envoyé explicitement, le CSRF ne s'applique pas.
			.csrf(c -> c.disable())
			.formLogin(c -> c.disable())
			.httpBasic(c -> c.disable())
			.logout(c -> c.disable())
			.sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
			.authorizeHttpRequests(a -> a
				.dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
				.requestMatchers(HttpMethod.POST, "/api/auth/logout").authenticated()
				.requestMatchers("/api/auth/**").permitAll()
				.requestMatchers(HttpMethod.GET, "/api/sites", "/api/shifts", "/api/missions").authenticated()
				.requestMatchers(HttpMethod.POST, "/api/missions/*/response").hasRole("EMPLOYEE")
				.requestMatchers("/api/**").hasRole("MANAGER")
				.anyRequest().denyAll())
			.exceptionHandling(e -> e
				.authenticationEntryPoint((req, res, x) -> write(res, 401, "Session expirée. Reconnectez-vous."))
				.accessDeniedHandler((req, res, x) -> write(res, 403, "Vous n’avez pas accès à cette action.")))
			.addFilterBefore(new TokenFilter(db), UsernamePasswordAuthenticationFilter.class)
			.build();
	}

	@Bean
	PasswordEncoder passwordEncoder() {
		return new BCryptPasswordEncoder();
	}

	/** Évite le compte par défaut de Spring Boot : la connexion passe par AuthController. */
	@Bean
	UserDetailsService noDefaultUser() {
		return name -> {
			throw new UsernameNotFoundException(name);
		};
	}

	private static void write(HttpServletResponse response, int status, String message) throws IOException {
		response.setStatus(status);
		response.setContentType("application/json;charset=UTF-8");
		response.getWriter().write("{\"message\":\"" + message + "\"}");
	}
}
