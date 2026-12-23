package io.github.duduri97.evacuation.sign;

/**
 * Sends one command to one sign and returns once the sign confirmed it.
 *
 * <p>A send that timed out may still arrive later, so the receiving side must ignore a command
 * whose revision is lower than the one it already shows.
 */
public interface SignGateway {

	void send(SignCommand command) throws Exception;
}
