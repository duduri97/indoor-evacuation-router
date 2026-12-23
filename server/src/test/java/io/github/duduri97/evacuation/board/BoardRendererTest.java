package io.github.duduri97.evacuation.board;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.image.BufferedImage;
import java.io.File;
import java.util.List;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;

import io.github.duduri97.evacuation.building.Building;
import io.github.duduri97.evacuation.building.SampleBuilding;
import io.github.duduri97.evacuation.routing.EvacuationGraph;
import io.github.duduri97.evacuation.routing.EvacuationRouter;
import io.github.duduri97.evacuation.sign.SignDirection;

class BoardRendererTest {

	private static final int GREEN = 0xFF047857;
	private static final int RED = 0xFFBE123C;

	private final Building building = SampleBuilding.load();
	private final EvacuationGraph graph = new EvacuationGraph(building);

	@Test
	void theRouteLeavesTowardsTheSameSideAsTheArrow() throws Exception {
		// Both signs lead west to the same exit. One reader looks north (exit on the left), one south (on the right).
		BufferedImage north = render("F1-CS-1", 0, List.of(), "board-facing-north.png");
		BufferedImage south = render("F1-CN-2", 180, List.of(), "board-facing-south.png");

		assertThat(direction("F1-CN-2")).isEqualTo(SignDirection.RIGHT);
		assertThat(countIn(north, GREEN, 440, 700)).isPositive();
		assertThat(countIn(north, GREEN, 1000, 1280)).isZero();
		// Facing south, the west exit is at the right-hand edge of the map.
		assertThat(countIn(south, GREEN, 1100, 1240)).isPositive();
		assertThat(countIn(south, GREEN, 440, 700)).isZero();
	}

	@Test
	void noRouteTurnsThePanelRedAndDrawsNoLine() throws Exception {
		BufferedImage image = render("F3-CS-2", 0, List.of("F3-ST1", "F3-ST2"), "board-no-route.png");

		assertThat(image.getRGB(20, 20)).isEqualTo(RED);
		assertThat(countInMap(image, GREEN)).isZero();
	}

	@Test
	void keepsSixteenToNineAtOtherWidths() {
		var sign = building.signs().getFirst();
		var image = new BoardRenderer(building).render(sign, SignDirection.NO_ROUTE, List.of(),
				java.util.OptionalLong.empty(), java.util.Optional.empty(), List.of(), 640);

		assertThat(image.getWidth()).isEqualTo(640);
		assertThat(image.getHeight()).isEqualTo(360);
	}

	private SignDirection direction(String signId) {
		var sign = sign(signId);
		var plan = new EvacuationRouter(graph).plan(List.of());
		int from = graph.indexOfNode(sign.nodeId());
		return SignDirection.between(graph.node(from), graph.node(plan.next(from).orElseThrow()), 0, sign.facing());
	}

	private BufferedImage render(String signId, int facing, List<String> blocked, String file) throws Exception {
		var sign = sign(signId);
		assertThat(sign.facing()).isEqualTo(facing);
		var plan = new EvacuationRouter(graph).plan(blocked);
		int from = graph.indexOfNode(sign.nodeId());
		var direction = plan.next(from).isEmpty() ? SignDirection.NO_ROUTE
				: SignDirection.between(graph.node(from), graph.node(plan.next(from).getAsInt()), 0, sign.facing());
		var image = new BoardRenderer(building).render(sign, direction, plan.path(from), plan.distanceMm(from),
				plan.exit(from), blocked, 1280);
		new File("target/boards").mkdirs();
		ImageIO.write(image, "png", new File("target/boards", file)); // to look at by eye
		return image;
	}

	private Building.Sign sign(String id) {
		return building.signs().stream().filter(s -> s.id().equals(id)).findFirst().orElseThrow();
	}

	private static long countInMap(BufferedImage image, int rgb) {
		return countIn(image, rgb, 401, image.getWidth());
	}

	private static long countIn(BufferedImage image, int rgb, int fromX, int toX) {
		long count = 0;
		for (int x = fromX; x < toX; x++) {
			for (int y = 0; y < image.getHeight(); y++) {
				if (image.getRGB(x, y) == rgb) {
					count++;
				}
			}
		}
		return count;
	}
}
