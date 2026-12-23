package io.github.duduri97.evacuation.api;

import java.time.Duration;
import java.util.List;
import java.util.stream.IntStream;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.server.ResponseStatusException;

import io.github.duduri97.evacuation.EvacuationService;
import io.github.duduri97.evacuation.EvacuationService.Snapshot;
import io.github.duduri97.evacuation.api.ApiModels.HazardUpdate;
import io.github.duduri97.evacuation.api.ApiModels.PlanNode;
import io.github.duduri97.evacuation.api.ApiModels.PlanSign;
import io.github.duduri97.evacuation.api.ApiModels.PlanView;
import io.github.duduri97.evacuation.api.ApiModels.RouteView;
import io.github.duduri97.evacuation.api.ApiModels.SignView;
import io.github.duduri97.evacuation.api.ApiModels.SpaceView;
import io.github.duduri97.evacuation.board.BoardImages;
import io.github.duduri97.evacuation.building.Building;
import io.github.duduri97.evacuation.building.BuildingStore;
import io.github.duduri97.evacuation.hazard.HazardState;
import io.github.duduri97.evacuation.sign.SignCommand;
import io.github.duduri97.evacuation.sign.SimulatedSignGateway;

@RestController
@RequestMapping("/api")
public class EvacuationController {

	private final EvacuationService service;
	private final BuildingStore buildings;
	private final SimulatedSignGateway signs;
	private final BoardImages boards;

	public EvacuationController(EvacuationService service, BuildingStore buildings, SimulatedSignGateway signs,
			BoardImages boards) {
		this.service = service;
		this.buildings = buildings;
		this.signs = signs;
		this.boards = boards;
	}

	@GetMapping("/building")
	Building building() {
		return service.building();
	}

	@GetMapping("/hazards")
	HazardState hazards() {
		return service.current().hazards();
	}

	@PutMapping("/hazards")
	PlanView replaceHazards(@RequestBody HazardUpdate update) {
		if (update.expectedRevision() == null || update.blockedSpaceIds() == null
				|| update.blockedSpaceIds().stream().anyMatch(id -> id == null)) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "expectedRevision and blockedSpaceIds are required");
		}
		return planView(service.replaceHazards(update.expectedRevision(), update.blockedSpaceIds()));
	}

	@GetMapping("/plan")
	PlanView plan() {
		return planView(service.current());
	}

	@GetMapping("/routes")
	RouteView route(@RequestParam String from) {
		int start = service.graph().indexOfNode(from);
		Snapshot snapshot = service.current();
		var path = snapshot.plan().path(start);
		var exit = snapshot.plan().exit(start);
		var distance = snapshot.plan().distanceMm(start);
		return new RouteView(snapshot.hazards().revision(), from, exit.isPresent(),
				snapshot.hazards().blockedSpaceIds().contains(service.graph().node(start).spaceId()),
				distance.isPresent() ? distance.getAsLong() : null, exit.map(Building.Exit::id).orElse(null),
				exit.map(Building.Exit::name).orElse(null), path.stream().map(Building.Node::id).toList());
	}

	@GetMapping("/signs")
	List<SignView> signs() {
		Snapshot snapshot = service.current();
		return service.building().signs().stream().map(sign -> {
			var shown = signs.shown(sign.id());
			return new SignView(sign.id(), service.direction(sign, snapshot.plan()),
					shown.map(SignCommand::direction).orElse(null),
					shown.map(command -> command.revision() == snapshot.hazards().revision()).orElse(false));
		}).toList();
	}

	@GetMapping("/spaces/at")
	SpaceView spaceAt(@RequestParam String floor, @RequestParam double easting, @RequestParam double northing) {
		return buildings.spaceAt(floor, easting, northing)
			.map(SpaceView::new)
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No space at this position"));
	}

	@GetMapping("/boards/{signId}.png")
	ResponseEntity<byte[]> board(@PathVariable String signId, @RequestParam(defaultValue = "1280") int width,
			WebRequest request) {
		if (width < 640 || width > 1920) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "width must be between 640 and 1920");
		}
		Building.Sign sign = service.building().signs().stream()
			.filter(candidate -> candidate.id().equals(signId))
			.findFirst()
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown sign id: " + signId));
		Snapshot snapshot = service.current();
		String etag = BoardImages.etag(snapshot.hazards(), signId, width);
		if (request.checkNotModified(etag)) {
			return null; // 304 is already written
		}
		return ResponseEntity.ok()
			.eTag(etag)
			.cacheControl(CacheControl.maxAge(Duration.ZERO).mustRevalidate())
			.contentType(MediaType.IMAGE_PNG)
			.body(boards.png(sign, snapshot, width));
	}

	private PlanView planView(Snapshot snapshot) {
		var graph = service.graph();
		var plan = snapshot.plan();
		var nodes = IntStream.range(0, graph.size()).mapToObj(i -> {
			var distance = plan.distanceMm(i);
			var next = plan.next(i);
			return new PlanNode(graph.node(i).id(), distance.isPresent() ? distance.getAsLong() : null,
					next.isPresent() ? graph.node(next.getAsInt()).id() : null);
		}).toList();
		var planned = service.building().signs().stream()
			.map(sign -> new PlanSign(sign.id(), service.direction(sign, plan)))
			.toList();
		return new PlanView(snapshot.hazards().revision(), snapshot.hazards().blockedSpaceIds(), nodes, planned);
	}
}
