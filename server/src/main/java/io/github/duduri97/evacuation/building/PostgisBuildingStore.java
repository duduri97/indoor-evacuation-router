package io.github.duduri97.evacuation.building;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.IntFunction;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionTemplate;

/** Imports the sample building into an empty database once, then serves it from PostGIS. */
@Repository
@Profile("postgis")
public class PostgisBuildingStore implements BuildingStore {

	private static final int SRID = 5186;

	private final JdbcTemplate jdbc;
	private final Building building;

	public PostgisBuildingStore(JdbcTemplate jdbc, TransactionTemplate transaction) {
		this.jdbc = jdbc;
		transaction.executeWithoutResult(status -> importIfEmpty(SampleBuilding.load()));
		this.building = read();
	}

	@Override
	public Building building() {
		return building;
	}

	@Override
	public Optional<String> spaceAt(String floorId, double easting, double northing) {
		return jdbc.queryForList("""
				SELECT id FROM space
				WHERE floor_id = ? AND ST_Covers(geom, ST_SetSRID(ST_MakePoint(?, ?), 5186))
				ORDER BY ST_Area(geom), seq LIMIT 1
				""", String.class, floorId, easting, northing).stream().findFirst();
	}

	private void importIfEmpty(Building b) {
		if (b.crs().srid() != SRID) {
			throw new IllegalStateException("The database stores EPSG:5186, but the building uses " + b.crs().srid());
		}
		// A second server starting at the same time waits here and then inserts nothing.
		int inserted = jdbc.update("""
				INSERT INTO building (name, notice, origin_easting, origin_northing, width, depth)
				VALUES (?, ?, ?, ?, ?, ?) ON CONFLICT DO NOTHING
				""", b.name(), b.notice(), b.crs().originEasting(), b.crs().originNorthing(), b.size().width(),
				b.size().depth());
		if (inserted == 0) {
			return;
		}
		double e = b.crs().originEasting();
		double n = b.crs().originNorthing();
		insert("INSERT INTO floor (seq, id, name, elevation, height) VALUES (?, ?, ?, ?, ?)", b.floors().size(), i -> {
			var f = b.floors().get(i);
			return new Object[] { i, f.id(), f.name(), f.elevation(), f.height() };
		});
		insert("INSERT INTO space (seq, id, floor_id, name, kind, geom) VALUES (?, ?, ?, ?, ?, ST_GeomFromText(?, 5186))",
				b.spaces().size(), i -> {
					var s = b.spaces().get(i);
					return new Object[] { i, s.id(), s.floor(), s.name(), s.kind(), polygonWkt(s.polygon(), e, n) };
				});
		insert("INSERT INTO node (seq, id, space_id, kind, geom) VALUES (?, ?, ?, ?, ST_SetSRID(ST_MakePoint(?, ?), 5186))",
				b.nodes().size(), i -> {
					var p = b.nodes().get(i);
					return new Object[] { i, p.id(), p.spaceId(), p.kind(), p.x() + e, p.y() + n };
				});
		insert("INSERT INTO link (seq, from_id, to_id, kind, length_mm) VALUES (?, ?, ?, ?, ?)", b.links().size(), i -> {
			var l = b.links().get(i);
			return new Object[] { i, l.from(), l.to(), l.kind(), l.lengthMm() };
		});
		insert("INSERT INTO building_exit (seq, id, node_id, name) VALUES (?, ?, ?, ?)", b.exits().size(), i -> {
			var x = b.exits().get(i);
			return new Object[] { i, x.id(), x.nodeId(), x.name() };
		});
		insert("INSERT INTO sign (seq, id, node_id, facing) VALUES (?, ?, ?, ?)", b.signs().size(), i -> {
			var s = b.signs().get(i);
			return new Object[] { i, s.id(), s.nodeId(), s.facing() };
		});
	}

	private void insert(String sql, int count, IntFunction<Object[]> row) {
		jdbc.batchUpdate(sql, IntStream.range(0, count).mapToObj(row).toList());
	}

	private static String polygonWkt(List<List<Double>> ring, double e, double n) {
		var closed = new ArrayList<>(ring);
		closed.add(ring.getFirst());
		return closed.stream()
			.map(p -> (p.get(0) + e) + " " + (p.get(1) + n))
			.collect(Collectors.joining(", ", "POLYGON((", "))"));
	}

	private Building read() {
		Map<String, Object> b = jdbc.queryForMap("SELECT * FROM building");
		double e = (double) b.get("origin_easting");
		double n = (double) b.get("origin_northing");
		var floors = jdbc.query("SELECT * FROM floor ORDER BY seq", (rs, i) -> new Building.Floor(rs.getString("id"),
				rs.getString("name"), rs.getDouble("elevation"), rs.getDouble("height")));
		var corners = jdbc.query("""
				SELECT s.id, ST_X(p.geom) AS x, ST_Y(p.geom) AS y
				FROM space s CROSS JOIN LATERAL ST_DumpPoints(s.geom) p
				WHERE p.path[2] < ST_NPoints(s.geom) ORDER BY s.seq, p.path[2]
				""", (rs, i) -> Map.entry(rs.getString("id"), List.of(local(rs.getDouble("x"), e), local(rs.getDouble("y"), n))))
			.stream()
			.collect(Collectors.groupingBy(Map.Entry::getKey, Collectors.mapping(Map.Entry::getValue, Collectors.toList())));
		var spaces = jdbc.query("SELECT id, floor_id, name, kind FROM space ORDER BY seq",
				(rs, i) -> new Building.Space(rs.getString("id"), rs.getString("floor_id"), rs.getString("name"),
						rs.getString("kind"), corners.get(rs.getString("id"))));
		var nodes = jdbc.query("""
				SELECT n.id, s.floor_id, n.space_id, ST_X(n.geom) AS x, ST_Y(n.geom) AS y, n.kind
				FROM node n JOIN space s ON s.id = n.space_id ORDER BY n.seq
				""", (rs, i) -> new Building.Node(rs.getString("id"), rs.getString("floor_id"), rs.getString("space_id"),
				local(rs.getDouble("x"), e), local(rs.getDouble("y"), n), rs.getString("kind")));
		var links = jdbc.query("SELECT * FROM link ORDER BY seq", (rs, i) -> new Building.Link(rs.getString("from_id"),
				rs.getString("to_id"), rs.getInt("length_mm"), rs.getString("kind")));
		var exits = jdbc.query("SELECT * FROM building_exit ORDER BY seq",
				(rs, i) -> new Building.Exit(rs.getString("id"), rs.getString("node_id"), rs.getString("name")));
		var signs = jdbc.query("SELECT * FROM sign ORDER BY seq",
				(rs, i) -> new Building.Sign(rs.getString("id"), rs.getString("node_id"), rs.getInt("facing")));
		return new Building((String) b.get("name"), (String) b.get("notice"), new Building.Crs(SRID, e, n),
				new Building.Size((double) b.get("width"), (double) b.get("depth")), floors, spaces, nodes, links, exits,
				signs);
	}

	/** Back to local metres, rounded to a millimetre to drop floating point noise from the large origin. */
	private static double local(double value, double origin) {
		return Math.round((value - origin) * 1000) / 1000.0;
	}
}
