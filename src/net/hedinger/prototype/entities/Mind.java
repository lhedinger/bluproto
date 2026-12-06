package net.hedinger.prototype.entities;

/**
 * A creature's decision method: it reads the {@link AgentIO} sensor vector and
 * writes the actuator vector, once per tick. That is the whole contract -- a
 * Mind never touches the world, so it is fully interchangeable.
 *
 * <p>Implementations may be <b>reactive</b> (compute outputs from inputs on the
 * spot -- a hand-written controller or a neural net) or <b>continuous/stateful</b>
 * (advance an internal process a slice at a time and latch outputs -- the LGP
 * {@link LgpMind}). The body treats them identically: fill sensors, call
 * {@link #think}, read actuators. Dummy entities just supply a trivial Mind.
 */
public interface Mind {

	/** Reads {@code sensors} and updates {@code actuators} for this tick. */
	void think(double[] sensors, double[] actuators);

	/**
	 * The same, with how each act went last tick: {@code status[a]} for act
	 * {@code a}, on the intent values ({@link AgentIO#INTENT_DONE} landed,
	 * {@link AgentIO#INTENT_PENDING} under way, {@link AgentIO#INTENT_INVALID}
	 * asked and could not, {@link AgentIO#INTENT_IDLE} not asked or not an
	 * event). A program reads it as what a {@code WRITE} to that act leaves in
	 * the carry; a mind with no use for it ignores it.
	 */
	default void think(double[] sensors, double[] actuators, double[] status) {
		think(sensors, actuators);
	}

	/** A human-readable listing of the policy, for the inspector; empty if the
	 * mind has nothing to show (e.g. a hard-coded controller). */
	default String[] disassemble(String[] sensorNames, String[] actuatorNames) {
		return new String[0];
	}
}
