package io.github.duduri97.evacuation.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import io.github.duduri97.evacuation.hazard.HazardStore;

@SpringBootTest(properties = "evacuation.signs.simulated-latency=1ms")
@AutoConfigureMockMvc
class EvacuationApiTest {

	@Autowired
	MockMvc mvc;

	@Autowired
	HazardStore hazards;

	@BeforeEach
	void clearHazards() throws Exception {
		update(hazards.current().revision(), "").andExpect(status().isOk());
	}

	@Test
	void aHazardChangesTheRoute() throws Exception {
		mvc.perform(get("/api/routes").param("from", "F1:S2@centre"))
			.andExpect(jsonPath("$.exitId").value("A"));

		update(hazards.current().revision(), "\"F1-S3\"").andExpect(status().isOk())
			.andExpect(jsonPath("$.blockedSpaceIds[0]").value("F1-S3"));

		mvc.perform(get("/api/routes").param("from", "F1:S2@centre"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.reachable").value(true))
			.andExpect(jsonPath("$.exitId").value(not("A")));
		mvc.perform(get("/api/routes").param("from", "F1:S3@centre"))
			.andExpect(jsonPath("$.startsInHazard").value(true))
			.andExpect(jsonPath("$.exitId").value("A"));
	}

	@Test
	void aPlaceWithoutAWayOutSaysSo() throws Exception {
		update(hazards.current().revision(), "\"F3-ST1\", \"F3-ST2\"").andExpect(status().isOk());

		mvc.perform(get("/api/routes").param("from", "F3:HALL@centre"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.reachable").value(false))
			.andExpect(jsonPath("$.distanceMm").isEmpty())
			.andExpect(jsonPath("$.nodeIds", hasSize(0)));
	}

	@Test
	void theSecondOfTwoEditorsGetsAConflictWithTheCurrentState() throws Exception {
		long seenByBoth = hazards.current().revision();
		update(seenByBoth, "\"F1-S3\"").andExpect(status().isOk());

		update(seenByBoth, "\"F2-HALL\"").andExpect(status().isConflict())
			.andExpect(jsonPath("$.currentRevision").value(seenByBoth + 1))
			.andExpect(jsonPath("$.blockedSpaceIds[0]").value("F1-S3"));
	}

	@Test
	void rejectsBadInputWithoutChangingAnything() throws Exception {
		long before = hazards.current().revision();
		update(before, "\"NOPE\"").andExpect(status().isBadRequest());
		update(before, "null").andExpect(status().isBadRequest());
		send("{}").andExpect(status().isBadRequest());
		send("not json").andExpect(status().isBadRequest());
		mvc.perform(get("/api/routes").param("from", "NOPE")).andExpect(status().isBadRequest());
		mvc.perform(get("/api/routes")).andExpect(status().isBadRequest());
		mvc.perform(get("/api/boards/NOPE.png")).andExpect(status().isNotFound());
		mvc.perform(get("/api/boards/F1-CS-1.png").param("width", "99999")).andExpect(status().isBadRequest());
		mvc.perform(get("/api/spaces/at").param("floor", "F1").param("easting", "0").param("northing", "0"))
			.andExpect(status().isNotFound());
		assertThat(hazards.current().revision()).isEqualTo(before);
	}

	@Test
	void signsEndUpShowingTheCurrentPlan() throws Exception {
		update(hazards.current().revision(), "\"F1-CS-E\"").andExpect(status().isOk());

		Instant deadline = Instant.now().plus(Duration.ofSeconds(5));
		while (true) {
			try {
				mvc.perform(get("/api/signs"))
					.andExpect(jsonPath("$", hasSize(24)))
					.andExpect(jsonPath("$[*].upToDate", everyItem(is(true))));
				return;
			}
			catch (AssertionError e) {
				if (Instant.now().isAfter(deadline)) {
					throw e;
				}
				Thread.sleep(20);
			}
		}
	}

	@Test
	void aBoardIsAPngThatIsOnlySentAgainAfterAChange() throws Exception {
		var first = mvc.perform(get("/api/boards/F1-CS-1.png"))
			.andExpect(status().isOk())
			.andExpect(content().contentType(MediaType.IMAGE_PNG))
			.andReturn()
			.getResponse();
		assertThat(first.getContentAsByteArray()).startsWith(0x89, 'P', 'N', 'G');
		String etag = first.getHeader("ETag");

		mvc.perform(get("/api/boards/F1-CS-1.png").header("If-None-Match", etag)).andExpect(status().isNotModified());
		update(hazards.current().revision(), "\"F1-CN-W\"").andExpect(status().isOk());
		var second = mvc.perform(get("/api/boards/F1-CS-1.png").header("If-None-Match", etag))
			.andExpect(status().isOk())
			.andReturn()
			.getResponse();
		assertThat(second.getContentAsByteArray()).isNotEqualTo(first.getContentAsByteArray());
	}

	@Test
	void findsTheSpaceOfASensorPosition() throws Exception {
		mvc.perform(get("/api/spaces/at").param("floor", "F2").param("easting", "74030").param("northing", "400018"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.spaceId").value("F2-HALL"));
	}

	private ResultActions update(long expectedRevision, String quotedIds) throws Exception {
		return send("{\"expectedRevision\":" + expectedRevision + ",\"blockedSpaceIds\":[" + quotedIds + "]}");
	}

	private ResultActions send(String body) throws Exception {
		return mvc.perform(put("/api/hazards").contentType(MediaType.APPLICATION_JSON).content(body));
	}
}
