package io.github.duduri97.evacuation.sign;

/** {@code revision} tells the receiver which hazard state this direction was calculated for. */
public record SignCommand(String signId, SignDirection direction, long revision) {
}
