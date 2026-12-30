package fr.proplanning.api.mission;

import java.util.List;
import java.util.UUID;

import fr.proplanning.api.mission.MissionService.Draft;
import fr.proplanning.api.mission.MissionService.Mission;
import fr.proplanning.api.security.CurrentUser;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/missions")
class MissionController {

	record Response(@NotNull(message = "Indiquez si vous êtes disponible.") Boolean available) {
	}

	record Confirmation(@NotEmpty(message = "Choisissez au moins un salarié.") List<@NotNull(message = "Salarié invalide.") UUID> employeeIds) {
	}

	private final MissionService service;

	MissionController(MissionService service) {
		this.service = service;
	}

	@GetMapping
	List<Mission> list(@AuthenticationPrincipal CurrentUser me) {
		return service.list(me);
	}

	@PostMapping
	Mission create(@AuthenticationPrincipal CurrentUser me, @Valid @RequestBody Draft body) {
		return service.create(me, body);
	}

	@PostMapping("/{id}/response")
	Mission respond(@AuthenticationPrincipal CurrentUser me, @PathVariable UUID id, @Valid @RequestBody Response body) {
		return service.respond(me, id, body.available());
	}

	@PostMapping("/{id}/confirm")
	Mission confirm(@AuthenticationPrincipal CurrentUser me, @PathVariable UUID id, @Valid @RequestBody Confirmation body) {
		return service.confirm(me, id, body.employeeIds());
	}

	@PostMapping("/{id}/close")
	Mission close(@AuthenticationPrincipal CurrentUser me, @PathVariable UUID id) {
		return service.close(me, id);
	}
}
