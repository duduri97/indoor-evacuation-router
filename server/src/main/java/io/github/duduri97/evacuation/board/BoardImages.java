package io.github.duduri97.evacuation.board;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.LinkedHashMap;
import java.util.Map;

import javax.imageio.ImageIO;

import org.springframework.stereotype.Component;

import io.github.duduri97.evacuation.EvacuationService;
import io.github.duduri97.evacuation.building.Building;
import io.github.duduri97.evacuation.hazard.HazardState;

/** Encodes boards as PNG and keeps the most recent ones, because every screen asks again and again. */
@Component
public class BoardImages {

	private static final int CACHE_SIZE = 48;

	private final EvacuationService service;
	private final BoardRenderer renderer;
	private final Map<String, byte[]> cache = new LinkedHashMap<>(CACHE_SIZE, 0.75f, true) {
		@Override
		protected boolean removeEldestEntry(Map.Entry<String, byte[]> eldest) {
			return size() > CACHE_SIZE;
		}
	};

	public BoardImages(EvacuationService service) {
		this.service = service;
		this.renderer = new BoardRenderer(service.building());
	}

	/** Uses the time as well as the revision: without a database, revisions start at 0 again after a restart. */
	public static String etag(HazardState hazards, String signId, int width) {
		return "\"" + hazards.updatedAt().toEpochMilli() + "-" + hazards.revision() + "-" + signId + "-" + width + "\"";
	}

	public byte[] png(Building.Sign sign, EvacuationService.Snapshot snapshot, int width) {
		String key = etag(snapshot.hazards(), sign.id(), width);
		synchronized (cache) {
			byte[] cached = cache.get(key);
			if (cached != null) {
				return cached;
			}
		}
		int start = service.graph().indexOfNode(sign.nodeId());
		BufferedImage image = renderer.render(sign, service.direction(sign, snapshot.plan()), snapshot.plan().path(start),
				snapshot.plan().distanceMm(start), snapshot.plan().exit(start), snapshot.hazards().blockedSpaceIds(), width);
		byte[] png = encode(image);
		synchronized (cache) {
			cache.put(key, png);
		}
		return png;
	}

	private static byte[] encode(BufferedImage image) {
		var out = new ByteArrayOutputStream();
		try {
			ImageIO.write(image, "png", out);
		}
		catch (IOException e) {
			throw new UncheckedIOException(e);
		}
		return out.toByteArray();
	}
}
