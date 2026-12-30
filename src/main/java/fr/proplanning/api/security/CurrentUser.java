package fr.proplanning.api.security;

import java.util.UUID;

/** Utilisateur connecté. L'entreprise vient toujours d'ici, jamais de la requête. */
public record CurrentUser(UUID id, UUID companyId, String role, UUID employeeId) {

	public boolean isEmployee() {
		return "EMPLOYEE".equals(role);
	}
}
