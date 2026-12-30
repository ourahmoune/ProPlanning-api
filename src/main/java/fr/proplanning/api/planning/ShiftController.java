package fr.proplanning.api.planning;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import fr.proplanning.api.planning.ShiftService.Draft;
import fr.proplanning.api.planning.ShiftService.Shift;
import fr.proplanning.api.security.CurrentUser;

import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/shifts")
class ShiftController {

	private final ShiftService service;

	ShiftController(ShiftService service) {
		this.service = service;
	}

	@GetMapping
	List<Shift> list(@AuthenticationPrincipal CurrentUser me, @RequestParam LocalDate from, @RequestParam LocalDate to,
			@RequestParam(required = false) UUID employeeId, @RequestParam(required = false) UUID siteId) {
		return service.list(me, from, to, employeeId, siteId);
	}

	@PostMapping
	Shift create(@AuthenticationPrincipal CurrentUser me, @Valid @RequestBody Draft body) {
		return service.create(me, body);
	}

	@PutMapping("/{id}")
	Shift update(@AuthenticationPrincipal CurrentUser me, @PathVariable UUID id, @Valid @RequestBody Draft body) {
		return service.update(me, id, body);
	}

	@DeleteMapping("/{id}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void delete(@AuthenticationPrincipal CurrentUser me, @PathVariable UUID id) {
		service.delete(me, id);
	}
}
