package net.osmand.router.junction;

/**
 * Shape of a junction as the user arriving at it sees it, see {@link Junction#getShape()}. The same junction is a T
 * when arriving by its foot and a side road when arriving along its bar.
 */
public enum JunctionShape {
	CROSS,
	/** Four branches, the side ones not at right angle. */
	X,
	T,
	FORK,
	SIDE_RIGHT,
	SIDE_LEFT,
	/** A side branch going back, to the right or the left. */
	BACK_RIGHT,
	BACK_LEFT,
	/** "Goose foot": three ways or more fanning out ahead from the same point. */
	FAN,
	/** Five branches or more spread all around. */
	STAR
}
