package fr.proplanning.api.auth;

import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
class AuthController {

	record Login(@NotNull(message = "L’e-mail est obligatoire.") String email,
			@NotNull(message = "Le mot de passe est obligatoire.") String password) {
	}

	record Registration(@NotBlank(message = "Le nom de l’entreprise est obligatoire.") String companyName,
			@NotBlank(message = "Le prénom est obligatoire.") String firstName,
			@NotBlank(message = "Le nom est obligatoire.") String lastName,
			@NotBlank(message = "L’e-mail est obligatoire.") @Email(message = "Adresse e-mail invalide.") String email,
			@NotNull(message = "Le mot de passe est obligatoire.") @Size(min = 8, message = "Le mot de passe doit contenir au moins 8 caractères.") String password) {
	}

	record Activation(@NotBlank(message = "Lien d’invitation invalide.") String token,
			@NotNull(message = "Le mot de passe est obligatoire.") @Size(min = 8, message = "Le mot de passe doit contenir au moins 8 caractères.") String password) {
	}

	record User(UUID id, String role, String firstName, String lastName, String email, String companyName, UUID employeeId) {
	}

	record AuthResponse(String token, User user) {
	}

	private final AuthService service;

	AuthController(AuthService service) {
		this.service = service;
	}

	@PostMapping("/login")
	AuthResponse login(@Valid @RequestBody Login body) {
		return service.login(body);
	}

	@PostMapping("/register")
	AuthResponse register(@Valid @RequestBody Registration body) {
		return service.register(body);
	}

	@PostMapping("/activate")
	AuthResponse activate(@Valid @RequestBody Activation body) {
		return service.activate(body);
	}

	@PostMapping("/logout")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void logout(@RequestHeader("Authorization") String authorization) {
		service.logout(authorization.substring(7));
	}
}
