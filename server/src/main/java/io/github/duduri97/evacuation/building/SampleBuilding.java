package io.github.duduri97.evacuation.building;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;

import org.springframework.core.io.ClassPathResource;

import tools.jackson.databind.json.JsonMapper;

public final class SampleBuilding {

	private SampleBuilding() {
	}

	public static Building load() {
		try (InputStream in = new ClassPathResource("sample-building.json").getInputStream()) {
			return JsonMapper.builder().build().readValue(in, Building.class);
		}
		catch (IOException e) {
			throw new UncheckedIOException("sample-building.json could not be read", e);
		}
	}
}
