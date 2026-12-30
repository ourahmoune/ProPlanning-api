package fr.proplanning.api.common;

import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestControllerAdvice
class ErrorHandler {

	private static final Logger log = LoggerFactory.getLogger(ErrorHandler.class);

	@ExceptionHandler
	ResponseEntity<?> handle(ApiException e) {
		return body(e.status().value(), e.getMessage());
	}

	@ExceptionHandler
	ResponseEntity<?> handle(MethodArgumentNotValidException e) {
		return body(400, e.getBindingResult().getAllErrors().get(0).getDefaultMessage());
	}

	@ExceptionHandler({ HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class })
	ResponseEntity<?> unreadable(Exception e) {
		return body(400, "Requête invalide : vérifiez les champs saisis.");
	}

	/** Filet de sécurité quand deux requêtes simultanées passent les vérifications en même temps. */
	@ExceptionHandler
	ResponseEntity<?> handle(DataIntegrityViolationException e) {
		log.warn("Contrainte de la base refusée", e);
		return body(409, "Cette modification est en conflit avec des données existantes.");
	}

	@ExceptionHandler
	ResponseEntity<?> handle(Exception e) {
		if (e instanceof ErrorResponse known) {
			int status = known.getStatusCode().value();
			return body(status, status == 404 ? "Ressource introuvable." : "Requête invalide.");
		}
		log.error("Erreur inattendue", e);
		return body(HttpStatus.INTERNAL_SERVER_ERROR.value(), "Une erreur est survenue. Réessayez.");
	}

	private static ResponseEntity<?> body(int status, String message) {
		return ResponseEntity.status(status).body(Map.of("message", message));
	}
}
