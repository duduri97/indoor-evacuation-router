package io.github.duduri97.evacuation.hazard;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Profile("postgis")
public class JdbcHazardStore implements HazardStore {

	private final JdbcTemplate jdbc;

	public JdbcHazardStore(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	/** One statement reads both tables, so the revision and the list always belong together. */
	@Override
	public HazardState current() {
		return jdbc.query("""
				SELECT s.revision, s.updated_at, h.space_id
				FROM hazard_state s LEFT JOIN hazard_space h ON true
				""", rs -> {
			var blocked = new ArrayList<String>();
			long revision = 0;
			OffsetDateTime updatedAt = null;
			while (rs.next()) {
				revision = rs.getLong("revision");
				updatedAt = rs.getObject("updated_at", OffsetDateTime.class);
				if (rs.getString("space_id") != null) {
					blocked.add(rs.getString("space_id"));
				}
			}
			if (updatedAt == null) {
				throw new IllegalStateException("hazard_state has no row");
			}
			return new HazardState(revision, blocked, updatedAt.toInstant());
		});
	}

	@Override
	@Transactional
	public HazardState replace(long expectedRevision, List<String> blockedSpaceIds) {
		// The row lock makes a concurrent update wait; it then sees the new revision and changes nothing.
		int updated = jdbc.update("UPDATE hazard_state SET revision = revision + 1, updated_at = now() WHERE revision = ?",
				expectedRevision);
		if (updated == 0) {
			throw new StaleRevisionException(expectedRevision, current());
		}
		jdbc.update("DELETE FROM hazard_space");
		jdbc.batchUpdate("INSERT INTO hazard_space (space_id) VALUES (?)",
				blockedSpaceIds.stream().distinct().map(id -> new Object[] { id }).toList());
		return current();
	}
}
