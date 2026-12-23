package io.github.duduri97.evacuation.board;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.geom.AffineTransform;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import io.github.duduri97.evacuation.building.Building;
import io.github.duduri97.evacuation.sign.SignDirection;

/**
 * Draws a 16:9 board with Java2D: a large arrow on the left and the floor map on the right.
 *
 * <p>The map is turned so that "up" is the way the reader is looking. An arrow to the right on the
 * map is then also to the right in the corridor.
 */
public final class BoardRenderer {

	private static final Logger log = LoggerFactory.getLogger(BoardRenderer.class);
	private static final Map<SignDirection, String> HEADLINE = Map.of(SignDirection.FORWARD, "앞으로 가세요",
			SignDirection.RIGHT, "오른쪽으로 가세요", SignDirection.BACK, "뒤로 돌아가세요", SignDirection.LEFT, "왼쪽으로 가세요",
			SignDirection.UP, "위층으로 가세요", SignDirection.DOWN, "아래층으로 가세요", SignDirection.NO_ROUTE, "안전한 경로 없음");
	private static final Color GREEN = new Color(0x047857);
	private static final Color RED = new Color(0xBE123C);
	private static final Color PAPER = new Color(0xFAFAF9);
	private static final Color CORRIDOR = new Color(0xE7E5E4);
	private static final Color WALL = new Color(0x78716C);
	private static final Color INK = new Color(0x292524);
	private static final Color HAZARD = new Color(0xFECDD3);

	private final Building building;
	private final String fontFamily;

	public BoardRenderer(Building building) {
		this.building = building;
		this.fontFamily = List.of("Pretendard", "Malgun Gothic", "NanumGothic", "Noto Sans CJK KR", "Noto Sans KR")
			.stream()
			.filter(name -> new Font(name, Font.PLAIN, 12).getFamily().equals(name)
					|| new Font(name, Font.PLAIN, 12).canDisplayUpTo("대피") == -1)
			.findFirst()
			.orElse(Font.SANS_SERIF);
		if (new Font(fontFamily, Font.PLAIN, 12).canDisplayUpTo("대피") != -1) {
			log.warn("No Korean font found. Board images will show empty boxes; install one such as fonts-nanum.");
		}
	}

	public BufferedImage render(Building.Sign sign, SignDirection direction, List<Building.Node> path,
			OptionalLong distanceMm, Optional<Building.Exit> exit, List<String> blockedSpaceIds, int width) {
		int height = width * 9 / 16;
		var image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
		Graphics2D g = image.createGraphics();
		try {
			g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
			g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
			g.scale(width / 1280.0, width / 1280.0); // everything below uses a 1280 x 720 canvas
			g.setColor(PAPER);
			g.fillRect(0, 0, 1280, 720);
			Building.Node here = node(sign.nodeId());
			drawInstruction(g, direction, distanceMm, exit);
			drawMap(g, sign, here, path, Set.copyOf(blockedSpaceIds));
		}
		finally {
			g.dispose();
		}
		return image;
	}

	private void drawInstruction(Graphics2D g, SignDirection direction, OptionalLong distanceMm,
			Optional<Building.Exit> exit) {
		boolean reachable = direction != SignDirection.NO_ROUTE;
		g.setColor(reachable ? GREEN : RED);
		g.fillRect(0, 0, 400, 720);
		g.setColor(Color.WHITE);
		var toPanel = AffineTransform.getTranslateInstance(200, 250);
		toPanel.scale(1.25, 1.25);
		g.fill(toPanel.createTransformedShape(symbol(direction)));
		centred(g, HEADLINE.get(direction), 200, 470, Font.BOLD, 40);
		if (reachable) {
			centred(g, exit.map(Building.Exit::name).orElse("출구") + "까지", 200, 545, Font.PLAIN, 28);
			centred(g, Math.round(distanceMm.orElse(0) / 1000.0) + " m", 200, 620, Font.BOLD, 64);
		}
		else {
			centred(g, "관리자의 안내를 따르세요", 200, 545, Font.PLAIN, 28);
		}
	}

	private void drawMap(Graphics2D g, Building.Sign sign, Building.Node here, List<Building.Node> path,
			Set<String> blocked) {
		Building.Floor floor = building.floors().stream().filter(f -> f.id().equals(here.floor())).findFirst().orElseThrow();
		g.setColor(INK);
		text(g, building.name() + "  " + floor.name(), 440, 70, Font.BOLD, 32);
		text(g, "현재 위치에서 보는 방향이 위쪽입니다", 440, 104, Font.PLAIN, 20);

		AffineTransform toBoard = headingUp(sign.facing(), new Rectangle2D.Double(440, 135, 800, 500));
		var spaces = building.spaces().stream().filter(space -> space.floor().equals(floor.id())).toList();
		g.setStroke(new BasicStroke(2.5f));
		for (Building.Space space : spaces) {
			Shape shape = toBoard.createTransformedShape(outline(space));
			boolean hazard = blocked.contains(space.id());
			g.setColor(hazard ? HAZARD : space.kind().equals("CORRIDOR") ? CORRIDOR : Color.WHITE);
			g.fill(shape);
			g.setColor(WALL);
			g.draw(shape);
		}
		for (Building.Space space : spaces) {
			boolean hazard = blocked.contains(space.id());
			if (hazard || !space.kind().equals("CORRIDOR")) {
				Rectangle2D box = outline(space).getBounds2D();
				// Routes run from the middle of a room to its door, so the name moves to the opposite side.
				double away = box.getCenterY() > building.size().depth() * 2 / 3 ? 2.6 : -2.6;
				Point2D p = toBoard.transform(new Point2D.Double(box.getCenterX(), box.getCenterY() + away), null);
				g.setColor(hazard ? RED : INK);
				centred(g, hazard ? "위험" : space.name(), p.getX(), p.getY() + 6, hazard ? Font.BOLD : Font.PLAIN, 17);
			}
		}
		drawRoute(g, toBoard, here, path);
		g.setColor(WALL);
		text(g, building.notice(), 440, 690, Font.PLAIN, 18);
	}

	/** Draws the part of the route on this floor; the rest continues on the next floor's boards. */
	private void drawRoute(Graphics2D g, AffineTransform toBoard, Building.Node here, List<Building.Node> path) {
		var onThisFloor = path.stream().takeWhile(node -> node.floor().equals(here.floor())).toList();
		if (onThisFloor.size() > 1) {
			var line = new Path2D.Double();
			Point2D previous = null;
			Point2D last = null;
			for (Building.Node node : onThisFloor) {
				Point2D p = toBoard.transform(new Point2D.Double(node.x(), node.y()), null);
				if (last == null) {
					line.moveTo(p.getX(), p.getY());
				}
				else {
					line.lineTo(p.getX(), p.getY());
					previous = last;
				}
				last = p;
			}
			g.setColor(GREEN);
			g.setStroke(new BasicStroke(9, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
			g.draw(line);
			var head = AffineTransform.getTranslateInstance(last.getX(), last.getY());
			head.rotate(Math.atan2(last.getY() - previous.getY(), last.getX() - previous.getX()));
			var triangle = new Path2D.Double();
			triangle.moveTo(18, 0);
			triangle.lineTo(-8, -17);
			triangle.lineTo(-8, 17);
			triangle.closePath();
			g.fill(head.createTransformedShape(triangle));
		}
		Point2D p = toBoard.transform(new Point2D.Double(here.x(), here.y()), null);
		g.setColor(Color.WHITE);
		g.fill(new Ellipse2D.Double(p.getX() - 14, p.getY() - 14, 28, 28));
		g.setColor(INK);
		g.fill(new Ellipse2D.Double(p.getX() - 10, p.getY() - 10, 20, 20));
	}

	/** Maps local metres into {@code box}, turned so that the {@code facing} direction points up. */
	private AffineTransform headingUp(int facing, Rectangle2D box) {
		double angle = Math.toRadians(facing);
		double cos = snap(Math.cos(angle));
		double sin = snap(Math.sin(angle));
		double w = building.size().width();
		double d = building.size().depth();
		// x to the reader's right, y downwards on screen
		var turn = new AffineTransform(cos, -sin, -sin, -cos, 0, 0);
		Rectangle2D turned = turn.createTransformedShape(new Rectangle2D.Double(0, 0, w, d)).getBounds2D();
		double scale = Math.min(box.getWidth() / turned.getWidth(), box.getHeight() / turned.getHeight());
		var result = AffineTransform.getTranslateInstance(box.getCenterX(), box.getCenterY());
		result.scale(scale, scale);
		result.translate(-turned.getCenterX(), -turned.getCenterY());
		result.concatenate(turn);
		return result;
	}

	/** cos(90°) is 6e-17 in floating point, which is enough to make wall lines one pixel crooked. */
	private static double snap(double value) {
		return Math.abs(value) < 1e-9 ? 0 : value;
	}

	private static Shape symbol(SignDirection direction) {
		if (direction == SignDirection.NO_ROUTE) {
			var cross = new Path2D.Double();
			cross.append(new Rectangle2D.Double(-100, -18, 200, 36), false);
			cross.append(new Rectangle2D.Double(-18, -100, 36, 200), false);
			cross.setWindingRule(Path2D.WIND_NON_ZERO);
			return AffineTransform.getRotateInstance(Math.PI / 4).createTransformedShape(cross);
		}
		var arrow = new Path2D.Double(); // points up
		arrow.moveTo(0, -100);
		arrow.lineTo(85, -10);
		arrow.lineTo(32, -10);
		arrow.lineTo(32, 100);
		arrow.lineTo(-32, 100);
		arrow.lineTo(-32, -10);
		arrow.lineTo(-85, -10);
		arrow.closePath();
		double turn = switch (direction) {
			case RIGHT -> Math.PI / 2;
			case BACK, DOWN -> Math.PI;
			case LEFT -> -Math.PI / 2;
			default -> 0;
		};
		return AffineTransform.getRotateInstance(turn).createTransformedShape(arrow);
	}

	private Building.Node node(String id) {
		return building.nodes().stream().filter(node -> node.id().equals(id)).findFirst().orElseThrow();
	}

	private static Path2D outline(Building.Space space) {
		var path = new Path2D.Double();
		path.moveTo(space.polygon().getFirst().get(0), space.polygon().getFirst().get(1));
		space.polygon().stream().skip(1).forEach(p -> path.lineTo(p.get(0), p.get(1)));
		path.closePath();
		return path;
	}

	private void text(Graphics2D g, String value, double x, double y, int style, int size) {
		g.setFont(new Font(fontFamily, style, size));
		g.drawString(value, (float) x, (float) y);
	}

	private void centred(Graphics2D g, String value, double x, double y, int style, int size) {
		g.setFont(new Font(fontFamily, style, size));
		text(g, value, x - g.getFontMetrics().stringWidth(value) / 2.0, y, style, size);
	}
}
