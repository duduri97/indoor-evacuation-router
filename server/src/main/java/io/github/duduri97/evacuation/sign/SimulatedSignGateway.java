package io.github.duduri97.evacuation.sign;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.stereotype.Component;

/** Stands in for real signs: answers after a fixed delay and keeps the newest command per sign. */
@Component
public class SimulatedSignGateway implements SignGateway {

	private final Map<String, SignCommand> shown = new ConcurrentHashMap<>();
	private final SignProperties properties;

	public SimulatedSignGateway(SignProperties properties) {
		this.properties = properties;
	}

	@Override
	public void send(SignCommand command) throws InterruptedException {
		Thread.sleep(properties.simulatedLatency());
		shown.merge(command.signId(), command, (old, incoming) -> incoming.revision() >= old.revision() ? incoming : old);
	}

	public Optional<SignCommand> shown(String signId) {
		return Optional.ofNullable(shown.get(signId));
	}
}
