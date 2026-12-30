package fr.proplanning.api.common;

import org.springframework.http.HttpStatus;

/** Erreur dont le message est affiché tel quel à l'utilisateur. */
public class ApiException extends RuntimeException {

	private final HttpStatus status;

	private ApiException(HttpStatus status, String message) {
		super(message);
		this.status = status;
	}

	public HttpStatus status() {
		return status;
	}

	public static ApiException invalid(String message) {
		return new ApiException(HttpStatus.BAD_REQUEST, message);
	}

	public static ApiException unauthorized(String message) {
		return new ApiException(HttpStatus.UNAUTHORIZED, message);
	}

	public static ApiException notFound() {
		return new ApiException(HttpStatus.NOT_FOUND, "Élément introuvable.");
	}

	public static ApiException conflict(String message) {
		return new ApiException(HttpStatus.CONFLICT, message);
	}
}
