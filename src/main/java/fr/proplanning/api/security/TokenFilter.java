package fr.proplanning.api.security;

import java.io.IOException;
import java.util.List;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/** Relit la session à chaque requête : un accès retiré cesse immédiatement de fonctionner. */
class TokenFilter extends OncePerRequestFilter {

	private final JdbcClient db;

	TokenFilter(JdbcClient db) {
		this.db = db;
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		String header = request.getHeader("Authorization");
		if (header != null && header.startsWith("Bearer ")) {
			db.sql("""
					SELECT u.id_utilisateur AS id, u.id_entreprise AS company_id, u.role, u.id_salarie AS employee_id
					FROM session_connexion s JOIN utilisateur u USING (id_utilisateur)
					WHERE s.jeton_hash = ? AND s.expire_le > now()""")
				.param(Tokens.hash(header.substring(7)))
				.query(CurrentUser.class)
				.optional()
				.ifPresent(user -> {
					var context = SecurityContextHolder.createEmptyContext();
					context.setAuthentication(new UsernamePasswordAuthenticationToken(user, null,
							List.of(new SimpleGrantedAuthority("ROLE_" + user.role()))));
					SecurityContextHolder.setContext(context);
				});
		}
		chain.doFilter(request, response);
	}
}
