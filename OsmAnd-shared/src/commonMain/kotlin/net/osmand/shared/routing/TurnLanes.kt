package net.osmand.shared.routing

import net.osmand.shared.routing.RoadSplitStructure.AttachedRoadInfo
import net.osmand.shared.util.KAlgorithms
import net.osmand.shared.util.KMapUtils
import kotlin.jvm.JvmStatic
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * Everything about turn lanes: reading `turn:lanes` off a road, working out which of them the driver
 * is allowed to be in, and turning that into the arrows shown for a manoeuvre.
 *
 * A lane is one int. Bit 0 says whether it is active for this manoeuvre - whether staying in it gets
 * you where the route goes - and the bits above it hold up to three turns the lane's sign shows,
 * primary first. [TurnType] owns that packing; this owns what to do with it.
 *
 * The second half of this works from the picture of the whole intersection - what else leaves it and
 * on which side - because a "keep left" only means anything when there is something to keep away
 * from. [RoadSplitStructure] is that picture.
 *
 * Based on the lane logic in `RouteResultPreparation` from OsmAnd-java. This provides common
 * lane preparation for all platforms. `TurnLanesCompatTest` checks compatibility with the Java
 * implementation.
 */
object TurnLanes {

	private const val TURN_DEGREE_MIN = 45.0
	private const val TURN_SLIGHT_DEGREE = 5.0
	internal const val MAX_SPEAK_PRIORITY = 5

	private const val REVERSE_LANE = "reverse"
	private const val REVERSE_RIGHT_LANE = "reverse_right"

	// turn:lanes value by TurnType.orderFromLeftToRight() + 5
	private val LANE_BY_TURN_ORDER = arrayOf(
		REVERSE_LANE, "sharp_left", "left", "slight_left", "",
		"through", "", "slight_right", "right", "sharp_right", REVERSE_RIGHT_LANE
	)

	// ---- reading the tags off a road ----

	/**
	 * The `turn:lanes` of [ro] as seen by someone driving towards [dirToNorthEastPi], or null when
	 * the road declares none. On a two way road the direction picks between the forward and the
	 * backward tag.
	 */
	@JvmStatic
	fun parseTurnLanes(ro: RouteDataObject, dirToNorthEastPi: Double): IntArray? {
		val turnLanes: String? = if (ro.getOneway() == 0) {
			// we should get direction to detect forward or backward
			val cmp = ro.directionRoute(0, true)
			if (abs(KMapUtils.alignAngleDifference(dirToNorthEastPi - cmp)) < PI / 2) {
				ro.getValue("turn:lanes:forward")
			} else {
				ro.getValue("turn:lanes:backward")
			}
		} else {
			ro.getValue("turn:lanes")
		}
		if (turnLanes == null) {
			return null
		}
		return calculateRawTurnLanes(convertReverseLanes(turnLanes)!!, 0)
	}

	/**
	 * An empty lane array sized by the road's `lanes` tags, for a road that says how many lanes it
	 * has but not what they are for. Null when the count cannot be read.
	 */
	@JvmStatic
	fun parseLanes(ro: RouteDataObject, dirToNorthEastPi: Double): IntArray? {
		var lns = 0
		try {
			if (ro.getOneway() == 0) {
				// we should get direction to detect forward or backward
				val cmp = ro.directionRoute(0, true)
				if (abs(KMapUtils.alignAngleDifference(dirToNorthEastPi - cmp)) < PI / 2) {
					if (ro.getValue("lanes:forward") != null) {
						lns = ro.getValue("lanes:forward")!!.toInt()
					}
				} else {
					if (ro.getValue("lanes:backward") != null) {
						lns = ro.getValue("lanes:backward")!!.toInt()
					}
				}
				if (lns == 0 && ro.getValue("lanes") != null) {
					lns = ro.getValue("lanes")!!.toInt() / 2
				}
			} else {
				lns = ro.getValue("lanes")!!.toInt()
			}
			if (lns > 0) {
				return IntArray(lns)
			}
		} catch (e: NumberFormatException) {
			// java caught the same and fell through to null
		} catch (e: NullPointerException) {
			// java's Integer.parseInt(null) threw this; the oneway branch has no null check
		}
		return null
	}

	private fun isFootOrCycleWay(r: RouteSegmentResult): Boolean {
		val highway = r.getObject().getHighway()
		return highway == "footway" || highway == "path" || highway == "cycleway"
				|| highway == "pedestrian" || highway == "steps" || highway == "bridleway"
	}

	/** A sidewalk or crossing that leaves a road is not a branch of that road to keep left or right of (#20765). */
	private fun withoutFootOrCycleWays(
		prevSegm: RouteSegmentResult, currentSegm: RouteSegmentResult, attachedRoutes: List<RouteSegmentResult>
	): List<RouteSegmentResult> {
		if (isFootOrCycleWay(prevSegm) || isFootOrCycleWay(currentSegm)) {
			return attachedRoutes
		}
		return attachedRoutes.filter { !isFootOrCycleWay(it) }
	}

	/** The `turn:lanes` string of [segment], from whichever tag its direction of travel calls for. */
	@JvmStatic
	fun getTurnLanesString(segment: RouteSegmentResult): String? {
		val turnLanes = if (segment.getObject().getOneway() == 0) {
			if (segment.isForwardDirection()) {
				segment.getObject().getValue("turn:lanes:forward")
			} else {
				segment.getObject().getValue("turn:lanes:backward")
			}
		} else {
			segment.getObject().getValue("turn:lanes")
		}
		return convertReverseLanes(turnLanes)
	}

	/**
	 * turn:lanes=reverse doesn't tell which way the u turn goes: it is made from the outermost lane,
	 * and the values are ordered from left to right, so only a trailing "reverse" is the right one.
	 */
	private fun convertReverseLanes(turnLanes: String?): String? {
		if (turnLanes == null || turnLanes == REVERSE_LANE || !turnLanes.endsWith(REVERSE_LANE)) {
			return turnLanes
		}
		return turnLanes.substring(0, turnLanes.length - REVERSE_LANE.length) + REVERSE_RIGHT_LANE
	}

	/**
	 * Unmarked lanes ("none" or empty) get the directions of the junction that the marked lanes do not
	 * describe: the straightest one goes through, left turns fill them from the left, right turns from
	 * the right. Example: left, through and right directions with "left|left|" give "left|left|through;right".
	 */
	fun convertNoneLanes(turnLanes: String, rs: RoadSplitStructure, currTurnLanes: String?): String {
		val lanes = splitKeepingEmpty(turnLanes, "|")
		var noneLanes = 0
		val marked = HashSet<Int>() // turns of the marked lanes by TurnType.orderFromLeftToRight()
		for (lane in lanes) {
			if (isNoneLane(lane)) {
				noneLanes++
				continue
			}
			for (option in splitDroppingTrailingEmpty(lane, ";")) {
				marked.add(laneOrder(option))
			}
		}
		val markedLeft = marked.count { it < 0 }
		val markedRight = marked.count { it > 0 }
		val allAngles = ArrayList(rs.attachedAngles)
		allAngles.add(rs.currentDeviation)
		allAngles.sortWith { c1, c2 -> c2.compareTo(c1) }
		val angles = ArrayList<Double>()
		var through: Double? = null

		// get through by angles (rough)
		for (angle in allAngles) {
			val order = turnOrder(angle)
			if (order != 0 && (if (order < 0) markedLeft else markedRight) > 0) {
				continue
			}
			angles.add(angle)
			val best = through
			if (abs(angle) <= TURN_DEGREE_MIN && (best == null || abs(angle) < abs(best))) {
				through = angle
			}
		}

		// get through by marked lanes
		val isNoneFromLeft = isNoneLane(lanes[0])
		val isNoneFromRight = isNoneLane(lanes[lanes.size - 1])
		val isTurnLanesContinuous = turnLanes == currTurnLanes
		if (turnLanes.contains("through") && isNoneFromLeft != isNoneFromRight && !isTurnLanesContinuous) {
			val ind = if (isNoneFromLeft) allAngles.size - 1 - markedRight else markedLeft
			if (ind >= 0 && ind < allAngles.size && abs(allAngles[ind]) <= TURN_DEGREE_MIN) {
				through = allAngles[ind]
			}
		}
		val straight = through
		if (straight != null) {
			angles.remove(straight)
		}
		// the outermost unmarked lanes take the outermost directions, extra ones are stacked
		val turns = ArrayList<Int>()
		var rightTurns = 0
		for (angle in angles) {
			val order = turnOrder(angle)
			if (order != 0 && !turns.contains(order)) {
				turns.add(order)
				rightTurns += if (order > 0) 1 else 0
			}
		}
		val noneValues = arrayOfNulls<String>(noneLanes)
		var leftInd = 0
		var rightInd = noneLanes - rightTurns
		for (order in turns) {
			val ind = if (order < 0) min(leftInd++, noneLanes - 1) else max(rightInd++, 0)
			val at = noneValues[ind]
			noneValues[ind] = (if (at == null) "" else "$at;") + LANE_BY_TURN_ORDER[order + 5]
		}
		val res = StringBuilder()
		var k = 0
		for (i in lanes.indices) {
			res.append(if (i > 0) "|" else "")
			val value = if (isNoneLane(lanes[i])) noneValues[k++] else null
			if (!isNoneLane(lanes[i])) {
				res.append(lanes[i])
			} else if (value == null) {
				var append = "through"
				if (i > 0 && TurnType.isRightTurn(TurnType.convertType(lanes[i - 1]))) {
					append = lanes[i - 1]
				} else if (i < lanes.size - 1 && TurnType.isLeftTurn(TurnType.convertType(lanes[i + 1]))) {
					append = lanes[i + 1]
				}
				res.append(append)
			} else {
				if (!isLeftToRight(lanes, i, value)) {
					return turnLanes
				}
				if (straight == null) {
					res.append(value)
				} else if (value.contains("right")) {
					res.append("through;").append(value)
				} else {
					res.append(value).append(";through")
				}
			}
		}
		return res.toString()
	}

	/** Turns given to the unmarked lane i have to keep the left to right order with the marked lanes. */
	private fun isLeftToRight(lanes: List<String>, i: Int, value: String): Boolean {
		for (j in lanes.indices) {
			for (marked in splitDroppingTrailingEmpty(lanes[j], ";")) {
				// a lane that ends by merging says nothing about where the other lanes turn
				if (isNoneLane(lanes[j]) || marked.startsWith("merge_to_")) {
					continue
				}
				for (option in splitDroppingTrailingEmpty(value, ";")) {
					if (if (j < i) laneOrder(marked) > laneOrder(option) else laneOrder(marked) < laneOrder(option)) {
						return false
					}
				}
			}
		}
		return true
	}

	private fun laneOrder(option: String): Int {
		return TurnType.orderFromLeftToRight(TurnType.convertType(option))
	}

	private fun turnOrder(angle: Double): Int {
		return TurnType.orderFromLeftToRight(getTurnByAngle(angle))
	}

	private fun isNoneLane(lane: String): Boolean {
		return lane.isEmpty() || "none" == lane
	}

	internal fun hasNoneLane(turnLanes: String?): Boolean {
		if (turnLanes != null) {
			for (lane in splitKeepingEmpty(turnLanes, "|")) {
				if (isNoneLane(lane)) {
					return true
				}
			}
		}
		return false
	}

	/** A road of the same name coming back the other way: the carriageway the route is already on. */
	private fun isOppositeWay(prevSegm: RouteSegmentResult, attached: RouteSegmentResult, deviation: Double): Boolean {
		if (prevSegm.getObject().getOneway() == 0 || attached.getObject().getOneway() == 0) {
			return false
		}
		val prevName = prevSegm.getObject().getName()
		return !prevName.isNullOrEmpty() && prevName == attached.getObject().getName()
				&& TurnType.isSharpOrReverse(getTurnByAngle(deviation))
	}

	/**
	 * Packs a `turn:lanes` string into one int per lane. [calcTurnType] is the turn being made, and
	 * decides which of a lane's several signs becomes its primary one: a lane that offers the turn
	 * the route takes shows that turn first.
	 */
	@JvmStatic
	fun calculateRawTurnLanes(turnLanes: String, calcTurnType: Int): IntArray {
		val splitLaneOptions = splitKeepingEmpty(turnLanes, "|")
		val lanes = IntArray(splitLaneOptions.size)
		for (i in splitLaneOptions.indices) {
			val laneOptions = splitDroppingTrailingEmpty(splitLaneOptions[i], ";")
			for (j in laneOptions.indices) {
				val turn = TurnType.convertType(laneOptions[j])
				val primary = TurnType.getPrimaryTurn(lanes[i])
				if (primary == 0) {
					TurnType.setPrimaryTurnAndReset(lanes, i, turn)
				} else {
					if (turn == calcTurnType ||
						(TurnType.isRightTurn(calcTurnType) && TurnType.isRightTurn(turn) && !TurnType.isRightTurnNoUTurn(primary)) ||
						(TurnType.isLeftTurn(calcTurnType) && TurnType.isLeftTurn(turn) && !TurnType.isLeftTurnNoUTurn(primary))
					) {
						TurnType.setPrimaryTurnShiftOthers(lanes, i, turn)
					} else if (TurnType.getSecondaryTurn(lanes[i]) == 0) {
						TurnType.setSecondaryTurn(lanes, i, turn)
					} else if (TurnType.getTertiaryTurn(lanes[i]) == 0) {
						TurnType.setTertiaryTurn(lanes, i, turn)
					} else {
						// ignore
					}
				}
			}
		}
		return lanes
	}

	/** Every distinct turn the string mentions, from left to right. */
	@JvmStatic
	fun getUniqTurnTypes(turnLanes: String): IntArray {
		val turnTypes = LinkedHashSet<Int>()
		val splitLaneOptions = splitKeepingEmpty(turnLanes, "|")
		for (i in splitLaneOptions.indices) {
			val laneOptions = splitDroppingTrailingEmpty(splitLaneOptions[i], ";")
			for (j in laneOptions.indices) {
				turnTypes.add(TurnType.convertType(laneOptions[j]))
			}
		}
		// the directions of the junction from left to right, the order of the tag doesn't matter
		return turnTypes.sortedBy { TurnType.orderFromLeftToRight(it) }.toIntArray()
	}

	/**
	 * How many lanes [attached] has, never less than one: from its own count, or from the number of
	 * lanes its `turn:lanes` describes, or half the count of a two way road.
	 */
	@JvmStatic
	fun countLanesMinOne(attached: RouteSegmentResult): Int {
		val oneway = attached.getObject().getOneway() != 0
		val lns = attached.getObject().getLanes()
		if (lns == 0) {
			val tls = getTurnLanesString(attached)
			if (tls != null) {
				return max(1, countOccurrences(tls, '|'))
			}
		}
		if (oneway) {
			return max(1, lns)
		}
		try {
			if (attached.isForwardDirection() && attached.getObject().getValue("lanes:forward") != null) {
				return attached.getObject().getValue("lanes:forward")!!.toInt()
			} else if (!attached.isForwardDirection() && attached.getObject().getValue("lanes:backward") != null) {
				return attached.getObject().getValue("lanes:backward")!!.toInt()
			}
		} catch (e: NumberFormatException) {
			// java printed the stack trace and carried on
			e.printStackTrace()
		}
		return max(1, (lns + 1) / 2)
	}

	private fun countOccurrences(haystack: String, needle: Char): Int {
		var count = 0
		for (i in haystack.indices) {
			if (haystack[i] == needle) {
				count++
			}
		}
		return count
	}

	// ---- which lanes are the ones to be in ----

	/** Turns bit 0 on for every lane whose primary sign is [mainTurnType]. True when any was. */
	@JvmStatic
	fun setAllowedLanes(mainTurnType: Int, lanesArray: IntArray): Boolean {
		var turnSet = false
		for (i in lanesArray.indices) {
			if (TurnType.getPrimaryTurn(lanesArray[i]) == mainTurnType) {
				// already primary
			} else if (TurnType.getSecondaryTurn(lanesArray[i]) == mainTurnType) {
				TurnType.setSecondaryToPrimary(lanesArray, i)
			} else if (TurnType.getTertiaryTurn(lanesArray[i]) == mainTurnType) {
				TurnType.setTertiaryToPrimary(lanesArray, i)
			} else {
				continue
			}
			lanesArray[i] = lanesArray[i] or 1
			turnSet = true
		}
		return turnSet
	}

	/**
	 * Marks the lanes between the two indices active, and promotes [activeTurn] to the primary sign
	 * of each of them so they all show the same arrow.
	 */
	@JvmStatic
	fun setActiveLanesRange(rawLanes: IntArray, activeBeginIndex: Int, activeEndIndex: Int, activeTurn: Int) {
		var k = activeBeginIndex
		while (k < rawLanes.size && k <= activeEndIndex) {
			rawLanes[k] = rawLanes[k] or 1
			k++
		}
		k = activeBeginIndex
		while (k < rawLanes.size && k <= activeEndIndex) {
			if (TurnType.getPrimaryTurn(rawLanes[k]) != activeTurn) {
				if (TurnType.getSecondaryTurn(rawLanes[k]) == activeTurn) {
					TurnType.setSecondaryToPrimary(rawLanes, k)
				} else if (TurnType.getTertiaryTurn(rawLanes[k]) == activeTurn) {
					TurnType.setTertiaryToPrimary(rawLanes, k)
				}
			}
			k++
		}
	}

	/**
	 * Whether any of the lanes in the range can serve [mainTurnType] - the same turn, or one close
	 * enough to count. A sharp turn or a u turn is only allowed from the outermost lane, which is
	 * what the two flags decide.
	 */
	@JvmStatic
	fun hasAllowedLanes(mainTurnType: Int, lanesArray: IntArray, startActiveIndex: Int, endActiveIndex: Int): Boolean {
		if (lanesArray.isEmpty() || startActiveIndex > endActiveIndex) {
			return false
		}
		val activeLines = IntArray(endActiveIndex - startActiveIndex + 1)
		var i = startActiveIndex
		var j = 0
		while (i <= endActiveIndex) {
			activeLines[j] = lanesArray[i]
			i++
			j++
		}
		val possibleSharpLeftOrUTurn = startActiveIndex == 0
		val possibleSharpRightOrUTurn = endActiveIndex == lanesArray.size - 1
		for (k in activeLines.indices) {
			val turnType = TurnType.getPrimaryTurn(activeLines[k])
			if (turnType == mainTurnType) {
				return true
			}
			if (TurnType.isLeftTurnNoUTurn(mainTurnType) && TurnType.isLeftTurnNoUTurn(turnType)) {
				return true
			}
			if (TurnType.isRightTurnNoUTurn(mainTurnType) && TurnType.isRightTurnNoUTurn(turnType)) {
				return true
			}
			if (mainTurnType == TurnType.C && TurnType.isSlightTurn(turnType)) {
				return true
			}
			if (possibleSharpLeftOrUTurn && TurnType.isSharpLeftOrUTurn(mainTurnType) && TurnType.isSharpLeftOrUTurn(turnType)) {
				return true
			}
			if (possibleSharpRightOrUTurn && TurnType.isSharpRightOrUTurn(mainTurnType) && TurnType.isSharpRightOrUTurn(turnType)) {
				return true
			}
		}
		return false
	}

	/**
	 * The manoeuvre to announce, taken from the active lanes rather than from the geometry: if the
	 * lane the driver must be in says "sharp right", that is the turn, whatever the angle suggested.
	 * Muted when three or more lanes all go more or less straight, which is not worth speaking.
	 */
	@JvmStatic
	fun getActiveTurnType(lanes: IntArray?, leftSide: Boolean, oldTurnType: TurnType): TurnType {
		if (lanes == null || lanes.isEmpty()) {
			return oldTurnType
		}
		var tp = oldTurnType.value
		var cnt = 0
		val isOldTurnTypeSharp = TurnType.isSharpOrReverse(tp)
		for (k in lanes.indices) {
			val ln = lanes[k]
			if ((ln and 1) > 0) {
				val oneActiveLane = intArrayOf(lanes[k])
				if (hasAllowedLanes(oldTurnType.value, oneActiveLane, 0, 0)) {
					tp = TurnType.getPrimaryTurn(lanes[k])
					if (isOldTurnTypeSharp && TurnType.isSharpOrReverse(tp)) {
						break
					}
				}
				cnt++
			}
		}
		val t = TurnType.valueOf(tp, leftSide)
		// mute when most lanes have a straight/slight direction
		if (cnt >= 3 && TurnType.isSlightTurn(t.value)) {
			t.isSkipToSpeak = true
		}
		return t
	}

	/** Every turn the lanes offer, left to right, with duplicates removed. */
	@JvmStatic
	fun getPossibleTurns(oLanes: IntArray, onlyPrimary: Boolean, uniqueFromActive: Boolean): Array<Int> {
		val possibleTurns = LinkedHashSet<Int>()
		val upossibleTurns = LinkedHashSet<Int>()
		for (i in oLanes.indices) {
			// Nothing is in the list to compare to, so add the first elements
			upossibleTurns.clear()
			upossibleTurns.add(TurnType.getPrimaryTurn(oLanes[i]))
			if (!onlyPrimary && TurnType.getSecondaryTurn(oLanes[i]) != 0) {
				upossibleTurns.add(TurnType.getSecondaryTurn(oLanes[i]))
			}
			if (!onlyPrimary && TurnType.getTertiaryTurn(oLanes[i]) != 0) {
				upossibleTurns.add(TurnType.getTertiaryTurn(oLanes[i]))
			}
			if (!uniqueFromActive) {
				possibleTurns.addAll(upossibleTurns)
			} else if ((oLanes[i] and 1) == 1) {
				if (possibleTurns.isNotEmpty()) {
					possibleTurns.retainAll(upossibleTurns)
					if (possibleTurns.isEmpty()) {
						break
					}
				} else {
					possibleTurns.addAll(upossibleTurns)
				}
			}
		}
		// Remove all turns from lanes not selected...because those aren't it
		if (uniqueFromActive) {
			for (i in oLanes.indices) {
				if ((oLanes[i] and 1) == 0) {
					possibleTurns.remove(TurnType.getPrimaryTurn(oLanes[i]))
					if (TurnType.getSecondaryTurn(oLanes[i]) != 0) {
						possibleTurns.remove(TurnType.getSecondaryTurn(oLanes[i]))
					}
					if (TurnType.getTertiaryTurn(oLanes[i]) != 0) {
						possibleTurns.remove(TurnType.getTertiaryTurn(oLanes[i]))
					}
				}
			}
		}
		val array = possibleTurns.toTypedArray()
		array.sortWith(compareBy { TurnType.orderFromLeftToRight(it) })
		return array
	}

	/**
	 * The one turn a set of active lanes agrees on, when there is one. With two on offer the choice
	 * falls to which end of the road the lanes sit at.
	 */
	@JvmStatic
	fun inferSlightTurnFromActiveLanes(oLanes: IntArray, mostLeft: Boolean, mostRight: Boolean): Int {
		val possibleTurns = getPossibleTurns(oLanes, false, false)
		if (possibleTurns.isEmpty()) {
			// No common turns, so can't determine anything.
			return 0
		}
		var infer = 0
		if (possibleTurns.size == 1) {
			infer = possibleTurns[0]
		} else if (possibleTurns.size == 2) {
			// this method could be adapted for 3+ turns
			infer = if (mostLeft && !mostRight) {
				possibleTurns[0]
			} else if (mostRight && !mostLeft) {
				possibleTurns[possibleTurns.size - 1]
			} else {
				possibleTurns[1]
			}
		} else {
			// 3+ turns: use the turn of the active lanes if it is the only one there
			val activeTurns = getPossibleTurns(oLanes, false, true)
			if (activeTurns.size == 1) {
				infer = activeTurns[0]
			}
		}
		return infer
	}

	// ---- making the lanes agree with the turn that was chosen ----

	/**
	 * Promotes [type] to the primary sign of every lane that offers it, and switches off the lanes
	 * that do not. Does nothing unless the manoeuvre really is [type] and some lane offers it.
	 */
	@JvmStatic
	fun inferActiveTurnLanesFromTurn(tt: TurnType, type: Int) {
		var found = false
		if (tt.value == type && tt.lanes != null) {
			for (it in tt.lanes!!.indices) {
				val turn = tt.lanes!![it]
				if (TurnType.getPrimaryTurn(turn) == type ||
					TurnType.getSecondaryTurn(turn) == type ||
					TurnType.getTertiaryTurn(turn) == type
				) {
					found = true
					break
				}
			}
		}
		if (found) {
			for (it in tt.lanes!!.indices) {
				val turn = tt.lanes!![it]
				if (TurnType.getPrimaryTurn(turn) != type) {
					if (TurnType.getSecondaryTurn(turn) == type) {
						val st = TurnType.getSecondaryTurn(turn)
						TurnType.setSecondaryTurn(tt.lanes!!, it, TurnType.getPrimaryTurn(turn))
						TurnType.setPrimaryTurn(tt.lanes!!, it, st)
					} else if (TurnType.getTertiaryTurn(turn) == type) {
						val st = TurnType.getTertiaryTurn(turn)
						TurnType.setTertiaryTurn(tt.lanes!!, it, TurnType.getPrimaryTurn(turn))
						TurnType.setPrimaryTurn(tt.lanes!!, it, st)
					} else {
						tt.lanes!![it] = turn and 1.inv()
					}
				} else {
					tt.lanes!![it] = turn or 1
				}
			}
		}
	}

	/**
	 * Makes every active lane show the same arrow, so the driver is not told to be in lanes that
	 * then disagree. The turn to settle on is the one they all share, or the one the next manoeuvre
	 * needs when this one is a keep.
	 */
	@JvmStatic
	fun inferCommonActiveLane(currentTurn: TurnType, nextTurn: TurnType) {
		val lanes = currentTurn.lanes!!
		val turnSet = HashSet<Int>()
		for (i in lanes.indices) {
			if (lanes[i] % 2 == 1) {
				turnSet.add(TurnType.getPrimaryTurn(lanes[i]))
				if (TurnType.getSecondaryTurn(lanes[i]) != 0) {
					turnSet.add(TurnType.getSecondaryTurn(lanes[i]))
				}
				if (TurnType.getTertiaryTurn(lanes[i]) != 0) {
					turnSet.add(TurnType.getTertiaryTurn(lanes[i]))
				}
			}
		}
		var singleTurn = 0
		if (turnSet.size == 1) {
			singleTurn = turnSet.iterator().next()
		} else if ((currentTurn.goAhead() || currentTurn.keepLeft() || currentTurn.keepRight()) &&
			turnSet.contains(nextTurn.value)
		) {
			val nextTurnLane = nextTurn.getActiveCommonLaneTurn()
			if (currentTurn.isPossibleLeftTurn && TurnType.isLeftTurn(nextTurn.value)) {
				singleTurn = nextTurn.value
			} else if (currentTurn.isPossibleLeftTurn && TurnType.isLeftTurn(nextTurnLane)) {
				singleTurn = nextTurnLane
			} else if (currentTurn.isPossibleRightTurn && TurnType.isRightTurn(nextTurn.value)) {
				singleTurn = nextTurn.value
			} else if (currentTurn.isPossibleRightTurn && TurnType.isRightTurn(nextTurnLane)) {
				singleTurn = nextTurnLane
			} else if ((currentTurn.goAhead() || currentTurn.keepLeft() || currentTurn.keepRight()) &&
				TurnType.isKeepDirectionTurn(nextTurnLane)
			) {
				singleTurn = nextTurnLane
			}
		}
		if (singleTurn == 0) {
			singleTurn = currentTurn.value
			if (singleTurn == TurnType.KL || singleTurn == TurnType.KR) {
				return
			}
		}
		for (i in lanes.indices) {
			if (lanes[i] % 2 == 1 && TurnType.getPrimaryTurn(lanes[i]) != singleTurn) {
				if (TurnType.getSecondaryTurn(lanes[i]) == singleTurn) {
					TurnType.setSecondaryTurn(lanes, i, TurnType.getPrimaryTurn(lanes[i]))
					TurnType.setPrimaryTurn(lanes, i, singleTurn)
				} else if (TurnType.getTertiaryTurn(lanes[i]) == singleTurn) {
					TurnType.setTertiaryTurn(lanes, i, TurnType.getPrimaryTurn(lanes[i]))
					TurnType.setPrimaryTurn(lanes, i, singleTurn)
				} else {
					if (lanes.size == 1) {
						return
					}
					// disable lane
					lanes[i] = lanes[i] - 1
				}
			}
		}
	}

	/**
	 * Narrows this manoeuvre's active lanes to the ones that still work for the next manoeuvre, so a
	 * driver told to keep left twice in a row ends up in a lane that serves both.
	 */
	@JvmStatic
	fun mergeTurnLanes(leftSide: Boolean, currentSegment: RouteSegmentResult, nextSegment: RouteSegmentResult): Boolean {
		val active = MergeTurnLaneTurn(currentSegment)
		val target = MergeTurnLaneTurn(nextSegment)
		if (active.activeLen < 2) {
			return false
		}
		if (target.activeStartIndex == -1) {
			return false
		}
		var changed = false
		if (target.isActiveTurnMostLeft()) {
			// let only the most left lanes be enabled
			if (target.activeLen < active.activeLen) {
				active.activeEndIndex -= (active.activeLen - target.activeLen)
				changed = true
			}
		} else if (target.isActiveTurnMostRight()) {
			// next turn is right
			// let only the most right lanes be enabled
			if (target.activeLen < active.activeLen) {
				active.activeStartIndex += (active.activeLen - target.activeLen)
				changed = true
			}
		} else {
			// next turn is get through (take out the left and the right turn)
			if (target.activeLen < active.activeLen) {
				if (target.originalLanes!!.size == active.activeLen) {
					active.activeEndIndex = active.activeStartIndex + target.activeEndIndex
					active.activeStartIndex += target.activeStartIndex
					changed = true
				} else {
					var straightActiveLen = 0
					var straightActiveBegin = -1
					for (i in active.activeStartIndex..active.activeEndIndex) {
						if (TurnType.hasAnyTurnLane(active.originalLanes!![i], TurnType.C)) {
							straightActiveLen++
							if (straightActiveBegin == -1) {
								straightActiveBegin = i
							}
						}
					}
					if (straightActiveBegin != -1 && straightActiveLen <= target.activeLen) {
						active.activeStartIndex = straightActiveBegin
						active.activeEndIndex = straightActiveBegin + straightActiveLen - 1
						changed = true
					} else {
						// cause the next-turn goes forward exclude left most and right most lane
						if (active.activeStartIndex == 0) {
							active.activeStartIndex++
							active.activeLen--
						}
						if (active.activeEndIndex == active.originalLanes!!.size - 1) {
							active.activeEndIndex--
							active.activeLen--
						}
						// java divided by a float 2f here, not by an int
						val ratio = (active.activeLen - target.activeLen) / 2f
						if (ratio > 0) {
							active.activeEndIndex = ceil(active.activeEndIndex - ratio).toInt()
							active.activeStartIndex = floor(active.activeStartIndex + ratio).toInt()
						}
						changed = true
					}
				}
			}
		}
		if (!changed) {
			return false
		}

		// set the allowed lane bit
		val disabled = active.disabledLanes!!
		for (i in disabled.indices) {
			if (i >= active.activeStartIndex && i <= active.activeEndIndex &&
				active.originalLanes!![i] % 2 == 1
			) {
				disabled[i] = disabled[i] or 1
			}
		}
		currentSegment.getTurnType()!!.lanes = disabled
		return true
	}

	/**
	 * Replaces a "keep left" or "keep right" that the lanes contradict with the turn the lanes
	 * actually show, so the arrow and the words do not point different ways.
	 */
	@JvmStatic
	fun replaceConfusingKeepTurnsWithLaneTurn(currentSegment: RouteSegmentResult, leftSide: Boolean) {
		if (currentSegment.getTurnType() == null) {
			return
		}
		val currentTurn = currentSegment.getTurnType()!!.value
		val activeTurn = currentSegment.getTurnType()!!.getActiveCommonLaneTurn()
		var changeToActive = false
		if (TurnType.isKeepDirectionTurn(currentTurn) && !TurnType.isKeepDirectionTurn(activeTurn)) {
			if (TurnType.isLeftTurn(currentTurn) && !TurnType.isLeftTurn(activeTurn)) {
				changeToActive = true
			}
			if (TurnType.isRightTurn(currentTurn) && !TurnType.isRightTurn(activeTurn)) {
				changeToActive = true
			}
		}
		if (changeToActive) {
			val turn = TurnType.valueOf(activeTurn, leftSide)
			turn.lanes = currentSegment.getTurnType()!!.lanes
			currentSegment.setTurnType(turn)
		}
	}

	// ---- the roads on the other side of the fork ----

	/**
	 * Gives every road leaving on one side a turn of its own, fanning outwards from [mainLaneType]
	 * so that two roads leaving to the left do not both become "turn left".
	 */
	@JvmStatic
	fun synteticAssignTurnTypes(rs: RoadSplitStructure, mainLaneType: Int, roads: MutableList<AttachedRoadInfo>, left: Boolean) {
		val col = if (left) rs.leftLanesInfo else rs.rightLanesInfo
		val sign = if (left) 1 else -1
		col.sortWith { o1, o2 -> sign * o1.attachedAngle.compareTo(o2.attachedAngle) }
		var type = mainLaneType
		for (i in col.indices.reversed()) {
			val info = col[i]
			val turnByAngle = getTurnByAngle(info.attachedAngle)
			type = if (left && turnByAngle >= type) {
				TurnType.getPrev(type)
			} else if (!left && turnByAngle <= type) {
				TurnType.getNext(type)
			} else {
				turnByAngle
			}
			info.turnType = type
			roads.add(info)
		}
	}

	/** The turn an angle amounts to, from a slight bend through to a u turn. */
	@JvmStatic
	fun getTurnByAngle(angle: Double): Int {
		var turnType = TurnType.C
		if (angle < -150) {
			turnType = TurnType.TRU
		} else if (angle < -120) {
			turnType = TurnType.TSHR
		} else if (angle < -TURN_DEGREE_MIN) {
			turnType = TurnType.TR
		} else if (angle <= -TURN_SLIGHT_DEGREE) {
			turnType = TurnType.TSLR
		} else if (angle > -TURN_SLIGHT_DEGREE && angle < TURN_SLIGHT_DEGREE) {
			turnType = TurnType.C
		} else if (angle < TURN_DEGREE_MIN) {
			turnType = TurnType.TSLL
		} else if (angle < 120) {
			turnType = TurnType.TL
		} else if (angle < 150) {
			turnType = TurnType.TSHL
		} else {
			turnType = TurnType.TU
		}
		return turnType
	}

	/**
	 * The manoeuvre to announce at a fork, given what the lanes on this road say and what the roads
	 * on the other side take with them. A "keep" is dropped when only one turn is left once the
	 * other side's turns are accounted for, or when the side being kept only goes straight anyway.
	 */
	@JvmStatic
	fun getTurnByCurrentTurns(
		otherSideLanesInfo: List<AttachedRoadInfo>?,
		rawLanes: IntArray,
		keepTurnType: Int,
		leftSide: Boolean
	): TurnType {
		val otherSideTurns = LinkedHashSet<Int>()
		if (otherSideLanesInfo != null) {
			for (li in otherSideLanesInfo) {
				val parsed = li.parsedLanes
				if (parsed != null) {
					for (i in parsed) {
						TurnType.collectTurnTypes(i, otherSideTurns)
					}
				}
			}
		}
		val collectedTurns = LinkedHashSet<Int>()
		for (ln in rawLanes) {
			TurnType.collectTurnTypes(ln, collectedTurns)
		}
		// from left to right: the arrows of one lane are not in that order ("right;through")
		val currentTurns = LinkedHashSet(collectedTurns.sortedBy { TurnType.orderFromLeftToRight(it) })
		var analyzedList = ArrayList(currentTurns)
		if (analyzedList.size > 1) {
			if (keepTurnType == TurnType.KL) {
				// no need analyze turns in left side (current direction)
				analyzedList.removeAt(0)
			} else if (keepTurnType == TurnType.KR) {
				// no need analyze turns in right side (current direction)
				analyzedList.removeAt(analyzedList.size - 1)
			}
			// Here we detect single case when turn lane continues on 1 road / single sign and all
			// other lane turns continue on the other side roads
			if (analyzedList.containsAll(otherSideTurns)) {
				currentTurns.removeAll(otherSideTurns)
				if (currentTurns.size == 1) {
					val detectedTurn = currentTurns.iterator().next()
					if (keepTurnType == TurnType.KR && TurnType.isLeftTurn(detectedTurn)) {
						return TurnType.valueOf(keepTurnType, leftSide)
					}
					if (keepTurnType == TurnType.KL && TurnType.isRightTurn(detectedTurn)) {
						return TurnType.valueOf(keepTurnType, leftSide)
					}
					return TurnType.valueOf(detectedTurn, leftSide)
				}
			} else {
				// Avoid "keep" instruction if active side contains only "through" moving
				analyzedList = ArrayList(currentTurns)
				if (keepTurnType == TurnType.KL && analyzedList[0] == TurnType.C) {
					return TurnType.valueOf(TurnType.C, leftSide)
				}
				if (keepTurnType == TurnType.KR && analyzedList[analyzedList.size - 1] == TurnType.C) {
					return TurnType.valueOf(TurnType.C, leftSide)
				}
			}
		}
		return TurnType.valueOf(keepTurnType, leftSide)
	}

	// ---- odds and ends ----

	/** How loudly a road deserves to be mentioned; the bigger the road, the smaller the number. */
	@JvmStatic
	fun highwaySpeakPriority(highway: String?): Int {
		if (highway == null || highway.endsWith("track") || highway.endsWith("services") ||
			highway.endsWith("service") || highway.endsWith("path")
		) {
			return MAX_SPEAK_PRIORITY
		}
		if (highway.endsWith("_link") || highway.endsWith("unclassified") || highway.endsWith("road") ||
			highway.endsWith("living_street") || highway.endsWith("residential")
		) {
			return 3
		}
		if (highway.endsWith("tertiary")) {
			return 2
		}
		if (highway.endsWith("secondary")) {
			return 1
		}
		return 0
	}

	/** Whether the string names [turnType] among its lanes. */
	@JvmStatic
	fun hasTurn(turnLanes: String?, turnType: Int): Boolean {
		if (turnLanes == null) {
			return false
		}
		for (lane in getUniqTurnTypes(turnLanes)) {
			if (lane == turnType) {
				return true
			}
		}
		return false
	}

	/** Whether any lane of the string is a sharp turn or a u turn. */
	@JvmStatic
	fun hasSharpOrReverseTurnLane(turnLanesPrevSegm: String?): Boolean {
		if (turnLanesPrevSegm == null) {
			return false
		}
		for (lane in getUniqTurnTypes(turnLanesPrevSegm)) {
			if (TurnType.isSharpOrReverse(lane)) {
				return true
			}
		}
		return false
	}

	/** Whether both roads offer exactly the same turns in the same order. */
	@JvmStatic
	fun hasSameTurnLanes(prevSegm: RouteSegmentResult, currentSegm: RouteSegmentResult): Boolean {
		val turnLanesPrevSegm = getTurnLanesString(prevSegm)
		val turnLanesCurrSegm = getTurnLanesString(currentSegm)
		if (turnLanesPrevSegm == null || turnLanesCurrSegm == null) {
			return false
		}
		val uniqPrev = getUniqTurnTypes(turnLanesPrevSegm)
		val uniqCurr = getUniqTurnTypes(turnLanesCurrSegm)
		if (uniqPrev.size != uniqCurr.size) {
			return false
		}
		for (i in uniqCurr.indices) {
			if (uniqPrev[i] != uniqCurr[i]) {
				return false
			}
		}
		return true
	}

	/** A Y split where the road narrows and the only road leaving it is wide enough to matter. */
	@JvmStatic
	fun isForkByLanes(curr: RouteSegmentResult, prev: RouteSegmentResult): Boolean {
		// check for Y-intersections with many lanes
		if (countLanesMinOne(curr) < countLanesMinOne(prev)) {
			val attachedRoutes = curr.getAttachedRoutes(curr.getStartPointIndex())
			if (attachedRoutes.size == 1) {
				return countLanesMinOne(attachedRoutes[0]) >= 2
			}
		}
		return false
	}

	// ---- the shape of the intersection, and the manoeuvre it calls for ----

	/**
	 * Looks at everything leaving the intersection and works out what the driver has to keep away
	 * from: how many roads go off to each side, how many lanes they take, and whether any of it is
	 * worth speaking. A road the previous one is forbidden to turn into does not count.
	 */
	@JvmStatic
	fun calculateRoadSplitStructure(
		prevSegm: RouteSegmentResult,
		currentSegm: RouteSegmentResult,
		attachedRoutes: List<RouteSegmentResult>,
		turnLanesPrevSegm: String?,
		prevBearingEnd: Float
	): RoadSplitStructure {
		val rs = RoadSplitStructure()
		rs.currentDeviation = KMapUtils.degreesDiff(prevBearingEnd.toDouble(), currentSegm.getBearingBegin().toDouble())
		val speakPriority = max(
			highwaySpeakPriority(prevSegm.getObject().getHighway()),
			highwaySpeakPriority(currentSegm.getObject().getHighway())
		)
		// java computed these in float and widened, because normalizeDegrees360 takes a float
		val currentAngle = KMapUtils.normalizeDegrees360(currentSegm.getBearingBegin()).toDouble()
		val prevAngle = KMapUtils.normalizeDegrees360(prevSegm.getBearingBegin() - 180).toDouble()
		val hasSharpOrReverseLane = hasSharpOrReverseTurnLane(turnLanesPrevSegm)
		val hasSameTurnLanes = hasSameTurnLanes(prevSegm, currentSegm)
		for (attached in attachedRoutes) {
			var restricted = false
			for (k in 0 until prevSegm.getObject().getRestrictionLength()) {
				if (prevSegm.getObject().getRestrictionId(k) == attached.getObject().getId() &&
					prevSegm.getObject().getRestrictionType(k) <= RouteDataObject.RESTRICTION_NO_STRAIGHT_ON
				) {
					restricted = true
					break
				}
			}
			if (restricted) {
				continue
			}
			val ex = KMapUtils.degreesDiff(attached.getBearingBegin().toDouble(), currentSegm.getBearingBegin().toDouble())
			val deviation = KMapUtils.degreesDiff(prevBearingEnd.toDouble(), attached.getBearingBegin().toDouble())
			if (isOppositeWay(prevSegm, attached, deviation)) {
				continue
			}
			val mpi = abs(deviation)
			val lanes = countLanesMinOne(attached)
			val smallStraightVariation = mpi < TURN_DEGREE_MIN
			val smallTargetVariation = abs(ex) < TURN_DEGREE_MIN
			val verySharpTurn = abs(ex) > 150
			val ai = AttachedRoadInfo()
			ai.speakPriority = highwaySpeakPriority(attached.getObject().getHighway())
			ai.attachedOnTheRight = ex >= 0
			ai.attachedAngle = deviation
			ai.parsedLanes = parseTurnLanes(attached.getObject(), attached.getBearingBegin() * PI / 180)
			ai.lanes = lanes
			rs.attachedAngles.add(deviation)

			if (!verySharpTurn || hasSharpOrReverseLane) {
				val attachedAngle = KMapUtils.normalizeDegrees360(attached.getBearingBegin()).toDouble()
				val rightSide: Boolean
				if (prevAngle > currentAngle) {
					// left side angle range contains 0 degree transition
					rightSide = attachedAngle > currentAngle && attachedAngle < prevAngle
				} else {
					// right side angle range contains 0 degree transition
					val leftSide = attachedAngle > prevAngle && attachedAngle < currentAngle
					rightSide = !leftSide
				}

				// check if need ignore right or left attached road
				if (hasSameTurnLanes && !smallTargetVariation && !smallStraightVariation) {
					if (rightSide && !hasTurn(turnLanesPrevSegm, TurnType.TR)) {
						// restricted
						continue
					} else if (!hasTurn(turnLanesPrevSegm, TurnType.TL)) {
						// restricted
						continue
					}
				}

				if (rightSide) {
					rs.roadsOnRight++
				} else {
					rs.roadsOnLeft++
				}
			}

			if (turnLanesPrevSegm != null || ai.speakPriority != MAX_SPEAK_PRIORITY || speakPriority == MAX_SPEAK_PRIORITY) {
				if (smallTargetVariation || smallStraightVariation) {
					if (ai.attachedOnTheRight) {
						rs.keepLeft = true
						rs.rightLanes += lanes
						rs.rightMaxPrio = max(rs.rightMaxPrio, highwaySpeakPriority(attached.getObject().getHighway()))
						rs.rightLanesInfo.add(ai)
					} else {
						rs.keepRight = true
						rs.leftLanes += lanes
						rs.leftMaxPrio = max(rs.leftMaxPrio, highwaySpeakPriority(attached.getObject().getHighway()))
						rs.leftLanesInfo.add(ai)
					}
					rs.speak = rs.speak || ai.speakPriority <= speakPriority
				}
			}
		}
		return rs
	}

	/** How many lanes all the roads leaving the intersection take with them. */
	@JvmStatic
	fun getAttachedLanesCount(rs: RoadSplitStructure): Int {
		var cnt = 0
		for (ri in rs.leftLanesInfo) {
			cnt += ri.lanes
		}
		for (ri in rs.rightLanesInfo) {
			cnt += ri.lanes
		}
		return cnt
	}

	/**
	 * The run of lanes the driver has to be in, as `[begin, end, turn]`, or `[-1, -1, 0]` when it
	 * cannot be worked out. [rs] may be null, in which case it is calculated here.
	 */
	@JvmStatic
	fun findActiveIndex(
		prevSegm: RouteSegmentResult,
		currentSegm: RouteSegmentResult,
		rawLanes: IntArray,
		rs: RoadSplitStructure?,
		turnLanes: String?
	): IntArray {
		val pair = intArrayOf(-1, -1, -1) // [activeBeginIndex, activeEndIndex, activeTurn]
		if (turnLanes == null) {
			return pair
		}
		var split = rs
		if (split == null) {
			val attachedRoutes = currentSegm.getAttachedRoutes(currentSegm.getStartPointIndex())
			if (!KAlgorithms.isEmpty(attachedRoutes)) {
				split = calculateRoadSplitStructure(prevSegm, currentSegm, attachedRoutes, turnLanes, prevSegm.getBearingEnd())
			}
		}
		if (split == null) {
			return pair
		}

		val directions = getUniqTurnTypes(turnLanes)
		if (split.roadsOnLeft + split.roadsOnRight >= directions.size) {
			return pair
		}

		if (findActiveIndexByLanes(pair, directions, split, rawLanes, prevSegm, currentSegm)) {
			return pair
		}

		findActiveIndexByUniqueDirections(pair, directions, split, rawLanes)

		return pair
	}

	/**
	 * The active run taken from the lane counts: when the road loses exactly as many lanes as the
	 * roads leaving it take, the ones that carry on are the ones to be in.
	 */
	private fun findActiveIndexByLanes(
		pair: IntArray,
		directions: IntArray,
		rs: RoadSplitStructure,
		rawLanes: IntArray,
		prevSegm: RouteSegmentResult,
		currentSegm: RouteSegmentResult
	): Boolean {
		val prevCntLanes = parseLanes(prevSegm.getObject(), prevSegm.getBearingBegin() * PI / 180)
		val curCntLanes = parseLanes(currentSegm.getObject(), currentSegm.getBearingBegin() * PI / 180)
		val attachedLanesCount = getAttachedLanesCount(rs)
		if (prevCntLanes != null && curCntLanes != null &&
			prevCntLanes.size > curCntLanes.size &&
			prevCntLanes.size == curCntLanes.size + attachedLanesCount
		) {
			if (rs.roadsOnLeft == 0 && rs.roadsOnRight > 0) {
				pair[0] = 0
				pair[1] = curCntLanes.size - 1
				pair[2] = directions[0]
				val secondary = TurnType.getSecondaryTurn(rawLanes[0])
				if (pair[2] == TurnType.TU && secondary != 0) {
					pair[2] = secondary
				}
				return true
			} else if (rs.roadsOnLeft > 0 && rs.roadsOnRight == 0) {
				pair[0] = rawLanes.size - curCntLanes.size
				pair[1] = rawLanes.size - 1
				pair[2] = directions[rs.roadsOnLeft]
				return true
			}
		}
		return false
	}

	/**
	 * The active run taken from the directions on offer: the roads leaving on the left take the
	 * leftmost of them and those on the right take the rightmost, so what is left in between is
	 * where the route goes.
	 */
	private fun findActiveIndexByUniqueDirections(pair: IntArray, directions: IntArray, rs: RoadSplitStructure, rawLanes: IntArray) {
		val startDirection = directions[rs.roadsOnLeft]
		val endDirection = directions[directions.size - rs.roadsOnRight - 1]
		for (i in rawLanes.indices) {
			val p = TurnType.getPrimaryTurn(rawLanes[i])
			val s = TurnType.getSecondaryTurn(rawLanes[i])
			val t = TurnType.getTertiaryTurn(rawLanes[i])
			if (p == startDirection || s == startDirection || t == startDirection) {
				pair[0] = i
				pair[2] = startDirection
				break
			}
		}
		for (i in rawLanes.indices.reversed()) {
			val p = TurnType.getPrimaryTurn(rawLanes[i])
			val s = TurnType.getSecondaryTurn(rawLanes[i])
			val t = TurnType.getTertiaryTurn(rawLanes[i])
			if (p == endDirection || s == endDirection || t == endDirection) {
				pair[1] = i
				break
			}
		}
		if (rs.roadsOnRight == 0 && TurnType.isRightTurn(getTurnByAngle(rs.currentDeviation))) {
			pair[2] = endDirection
		}
	}

	/**
	 * A turn of 45 degrees or more that has no lanes gets a picture of the junction (#20765). Runs after the
	 * passes that read lanes, so the picture changes no turn, no voice and no lanes of another turn.
	 */
	@JvmStatic
	fun addJunctionLanes(result: List<RouteSegmentResult>) {
		for (i in 1 until result.size) {
			val t = result[i].getTurnType()
			if (t == null || t.lanes != null || t.isRoundAbout() || abs(t.turnAngle).toDouble() < TURN_DEGREE_MIN) {
				continue
			}
			t.lanes = getJunctionLanes(result[i - 1], result[i], (-t.turnAngle).toDouble(), t.value)
		}
	}

	/**
	 * One arrow for each road leaving the junction, named by its angle, with the route's arrow active.
	 * Sidewalks and cycleways are left out while the route is on a road. A road with one lane gets one lane
	 * holding up to three arrows; more lanes share the arrows from left to right.
	 */
	private fun getJunctionLanes(prev: RouteSegmentResult, rr: RouteSegmentResult, mpi: Double, routeTurn: Int): IntArray? {
		val attached = withoutFootOrCycleWays(prev, rr, rr.getAttachedRoutes(rr.getStartPointIndex()))
		if (attached.isEmpty()) {
			return null
		}
		val byAngle = mutableListOf<Pair<Double, Int>>()
		fun put(angle: Double, turn: Int) {
			val idx = byAngle.indexOfFirst { it.first.compareTo(angle) == 0 }
			if (idx >= 0) byAngle[idx] = Pair(angle, turn) else byAngle.add(Pair(angle, turn))
		}
		put(mpi, routeTurn)
		for (a in attached) {
			val deviation = KMapUtils.degreesDiff(prev.getBearingEnd().toDouble(), a.getBearingBegin().toDouble())
			if (isRestricted(prev, a) || isOppositeWay(prev, a, deviation) || abs(deviation) > 165) {
				continue
			}
			put(deviation, getTurnByAngle(deviation))
		}
		// left (positive angle) first
		val turns = mutableListOf<Int>()
		for ((_, turn) in byAngle.sortedByDescending { it.first }) {
			if (!turns.contains(turn)) {
				turns.add(turn)
			}
		}
		if (turns.size < 2) {
			return null
		}
		val lanesCount = countLanesMinOne(prev)
		val lanes = IntArray(lanesCount)
		for (i in 0 until lanesCount) {
			val laneTurns = if (lanesCount == 1) {
				turns.toMutableList()
			} else {
				val from = (i.toLong() * turns.size / lanesCount).toInt()
				val to = max(from, ((i + 1).toLong() * turns.size / lanesCount).toInt() - 1)
				turns.subList(from, to + 1).toMutableList()
			}
			val active = laneTurns.remove(routeTurn)
			if (active) {
				laneTurns.add(0, routeTurn)
			}
			TurnType.setPrimaryTurn(lanes, i, laneTurns[0])
			if (laneTurns.size > 1) {
				TurnType.setSecondaryTurn(lanes, i, laneTurns[1])
			}
			if (laneTurns.size > 2) {
				TurnType.setTertiaryTurn(lanes, i, laneTurns[2])
			}
			if (active) {
				lanes[i] = lanes[i] or 1
			}
		}
		return lanes
	}

	private fun isRestricted(prev: RouteSegmentResult, attached: RouteSegmentResult): Boolean {
		for (k in 0 until prev.getObject().getRestrictionLength()) {
			if (prev.getObject().getRestrictionId(k) == attached.getObject().getId()
				&& prev.getObject().getRestrictionType(k) <= RouteDataObject.RESTRICTION_NO_STRAIGHT_ON
			) {
				return true
			}
		}
		return false
	}

	/**
	 * The lanes of the road being left, with the ones that serve [mainTurnType] switched on. Falls
	 * back to the previous manoeuvre's own lanes on a short segment that carries no `turn:lanes`.
	 */
	@JvmStatic
	fun getTurnLanesInfo(prevSegm: RouteSegmentResult, currentSegm: RouteSegmentResult, mainTurnType: Int): IntArray? {
		var turnLanes = getTurnLanesString(prevSegm)
		val inherited = turnLanes == null
		val lanesArray: IntArray
		if (turnLanes == null) {
			val prevTurn = prevSegm.getTurnType()
			if (prevTurn?.lanes != null && prevSegm.getDistance() < 60) {
				// calculate for short segment junctions with missing turn:lanes
				val lns = prevTurn.lanes!!
				val lst = ArrayList<Int>()
				for (i in lns.indices) {
					if (lns[i] % 2 == 1) {
						lst.add((lns[i] shr 1) shl 1)
					}
				}
				if (lst.isEmpty()) {
					return null
				}
				lanesArray = lst.toIntArray()
			} else {
				return null
			}
		} else {
			var converted: String = turnLanes
			if (hasNoneLane(converted)) {
				val attachedRoutes = currentSegm.getAttachedRoutes(currentSegm.getStartPointIndex())
				val rs = calculateRoadSplitStructure(
					prevSegm, currentSegm, attachedRoutes, converted, prevSegm.getBearingEnd()
				)
				converted = convertNoneLanes(converted, rs, getTurnLanesString(currentSegm))
			}
			turnLanes = converted
			lanesArray = calculateRawTurnLanes(converted, mainTurnType)
		}

		var isSet = false
		val act = findActiveIndex(prevSegm, currentSegm, lanesArray, null, turnLanes)
		val startIndex = act[0]
		val endIndex = act[1]
		var activeTurn = act[2]
		if (!hasAllowedLanes(mainTurnType, intArrayOf(activeTurn shl 1), 0, 0)) {
			activeTurn = -1
		}
		if (activeTurn == TurnType.TU) {
			activeTurn = -1
		}
		if (startIndex != -1 && endIndex != -1) {
			if (hasAllowedLanes(mainTurnType, lanesArray, startIndex, endIndex)) {
				for (k in startIndex..endIndex) {
					val oneActiveLane = intArrayOf(lanesArray[k])
					if (hasAllowedLanes(mainTurnType, oneActiveLane, 0, 0)) {
						if (TurnType.getSecondaryTurn(lanesArray[k]) == activeTurn) {
							TurnType.setSecondaryToPrimary(lanesArray, k)
						}
						if (TurnType.getTertiaryTurn(lanesArray[k]) == activeTurn) {
							TurnType.setTertiaryToPrimary(lanesArray, k)
						}
						lanesArray[k] = lanesArray[k] or 1
					}
				}
				isSet = true
			}
		}
		if (!isSet) {
			// Manually set the allowed lanes.
			isSet = setAllowedLanes(mainTurnType, lanesArray)
		}
		if (!isSet && inherited) {
			// Lanes taken over from the previous turn that allow none of this turn would show no lane to take (#20765)
			return null
		}
		return lanesArray
	}

	/**
	 * The manoeuvre for leaving an intersection something else also leaves, or null when nothing
	 * leaves it and there is nothing to keep away from.
	 */
	@JvmStatic
	fun attachKeepLeftInfoAndLanes(
		leftSide: Boolean,
		prevSegm: RouteSegmentResult,
		currentSegm: RouteSegmentResult,
		twiceRoadPresent: Boolean,
		prevBearingEnd: Float
	): TurnType? {
		val attachedRoutes = withoutFootOrCycleWays(prevSegm, currentSegm,
			currentSegm.getAttachedRoutes(currentSegm.getStartPointIndex()))
		if (attachedRoutes.isEmpty()) {
			return null
		}
		var turnLanesPrevSegm = if (twiceRoadPresent) null else getTurnLanesString(prevSegm)
		// keep left/right
		var rs = calculateRoadSplitStructure(prevSegm, currentSegm, attachedRoutes, turnLanesPrevSegm, prevBearingEnd)
		if (rs.roadsOnLeft + rs.roadsOnRight == 0) {
			return null
		}

		val withNone = turnLanesPrevSegm
		if (withNone != null && hasNoneLane(withNone)) {
			val converted = convertNoneLanes(withNone, rs, getTurnLanesString(currentSegm))
			if (converted != withNone) {
				turnLanesPrevSegm = converted
				rs = calculateRoadSplitStructure(prevSegm, currentSegm, attachedRoutes, converted, prevBearingEnd)
			}
		}

		// turn lanes exist
		if (turnLanesPrevSegm != null) {
			return createKeepLeftRightTurnBasedOnTurnTypes(rs, prevSegm, currentSegm, turnLanesPrevSegm, leftSide)
		}

		// turn lanes don't exist
		if (rs.keepLeft || rs.keepRight) {
			return createSimpleKeepLeftRightTurn(leftSide, prevSegm, currentSegm, rs)
		}
		return null
	}

	/** The manoeuvre when the road being left declares its lanes, so the lanes decide. */
	@JvmStatic
	fun createKeepLeftRightTurnBasedOnTurnTypes(
		rs: RoadSplitStructure,
		prevSegm: RouteSegmentResult,
		currentSegm: RouteSegmentResult,
		turnLanes: String,
		leftSide: Boolean
	): TurnType? {
		// Maybe going straight at a 90-degree intersection
		var t = TurnType.valueOf(TurnType.C, leftSide)
		val rawLanes = calculateRawTurnLanes(turnLanes, TurnType.C)
		var possiblyLeftTurn = rs.roadsOnLeft == 0
		var possiblyRightTurn = rs.roadsOnRight == 0
		for (k in rawLanes.indices) {
			val turn = TurnType.getPrimaryTurn(rawLanes[k])
			val sturn = TurnType.getSecondaryTurn(rawLanes[k])
			val tturn = TurnType.getTertiaryTurn(rawLanes[k])
			if (turn == TurnType.TU || sturn == TurnType.TU || tturn == TurnType.TU) {
				possiblyLeftTurn = true
			}
			if (turn == TurnType.TRU || sturn == TurnType.TRU || tturn == TurnType.TRU) {
				possiblyRightTurn = true
			}
		}

		val act = findActiveIndex(prevSegm, currentSegm, rawLanes, rs, turnLanes)
		val activeBeginIndex = act[0]
		val activeEndIndex = act[1]
		val activeTurn = act[2]
		if (activeBeginIndex == -1 || activeEndIndex == -1 || activeBeginIndex > activeEndIndex) {
			// something went wrong
			return createSimpleKeepLeftRightTurn(leftSide, prevSegm, currentSegm, rs)
		}
		val leftOrRightKeep = (rs.keepLeft && !rs.keepRight) || (!rs.keepLeft && rs.keepRight)
		if (leftOrRightKeep) {
			setActiveLanesRange(rawLanes, activeBeginIndex, activeEndIndex, activeTurn)
			val tp = inferSlightTurnFromActiveLanes(rawLanes, rs.keepLeft, rs.keepRight)
			// Checking to see that there is only one unique turn
			if (tp != 0) {
				// add extra lanes with same turn
				for (i in rawLanes.indices) {
					if (TurnType.getSecondaryTurn(rawLanes[i]) == tp) {
						TurnType.setSecondaryToPrimary(rawLanes, i)
						rawLanes[i] = rawLanes[i] or 1
					} else if (TurnType.getPrimaryTurn(rawLanes[i]) == tp) {
						rawLanes[i] = rawLanes[i] or 1
					}
				}
			}
			if (tp != t.value && tp != 0) {
				t = TurnType.valueOf(tp, leftSide)
			} else {
				// use keepRight and keepLeft turns when attached road doesn't have lanes
				// or prev segment has more then 1 turn to the active lane
				if (rs.keepRight && !rs.keepLeft) {
					t = getTurnByCurrentTurns(rs.leftLanesInfo, rawLanes, TurnType.KR, leftSide)
				} else if (rs.keepLeft && !rs.keepRight) {
					t = getTurnByCurrentTurns(rs.rightLanesInfo, rawLanes, TurnType.KL, leftSide)
				}
			}
		} else {
			setActiveLanesRange(rawLanes, activeBeginIndex, activeEndIndex, activeTurn)
			t = getActiveTurnType(rawLanes, leftSide, t)
		}
		t.lanes = rawLanes
		t.isPossibleLeftTurn = possiblyLeftTurn
		t.isPossibleRightTurn = possiblyRightTurn
		return t
	}

	/**
	 * The manoeuvre when the road being left declares no lanes, so the geometry decides and the
	 * lanes are invented: one arrow per lane of the road being left, the active ones in the middle
	 * or to whichever side carries on.
	 */
	@JvmStatic
	fun createSimpleKeepLeftRightTurn(
		leftSide: Boolean,
		prevSegm: RouteSegmentResult,
		currentSegm: RouteSegmentResult,
		rs: RoadSplitStructure
	): TurnType? {
		val deviation = KMapUtils.degreesDiff(prevSegm.getBearingEnd().toDouble(), currentSegm.getBearingBegin().toDouble())
		val makeSlightTurn = abs(deviation) > TURN_SLIGHT_DEGREE

		var t: TurnType
		var mainLaneType = TurnType.C

		if (rs.keepLeft || rs.keepRight) {
			if (deviation < -TURN_SLIGHT_DEGREE && makeSlightTurn) {
				t = TurnType.valueOf(TurnType.TSLR, leftSide)
				mainLaneType = TurnType.TSLR
			} else if (deviation > TURN_SLIGHT_DEGREE && makeSlightTurn) {
				t = TurnType.valueOf(TurnType.TSLL, leftSide)
				mainLaneType = TurnType.TSLL
			} else if (rs.keepLeft && rs.keepRight) {
				t = TurnType.valueOf(TurnType.C, leftSide)
			} else {
				t = TurnType.valueOf(if (rs.keepLeft) TurnType.KL else TurnType.KR, leftSide)
			}
		} else {
			return null
		}

		val currentLanesCount = countLanesMinOne(currentSegm)
		val prevLanesCount = countLanesMinOne(prevSegm)
		val oneLane = currentLanesCount == 1 && prevLanesCount == 1
		val lanes: IntArray

		if (oneLane) {
			lanes = createCombinedTurnTypeForSingleLane(rs, deviation)
			t.lanes = lanes
			val active = t.getActiveCommonLaneTurn()
			if (active > 0 && (!TurnType.isKeepDirectionTurn(active) || !TurnType.isKeepDirectionTurn(t.value))) {
				t = TurnType.valueOf(active, leftSide)
			}
		} else {
			lanes = IntArray(prevLanesCount)
			val ltr = rs.leftLanes < rs.rightLanes
			val roads = ArrayList<AttachedRoadInfo>()
			val mainType = AttachedRoadInfo()
			mainType.lanes = currentLanesCount
			mainType.speakPriority = highwaySpeakPriority(currentSegm.getObject().getHighway())
			mainType.turnType = mainLaneType
			roads.add(mainType)

			synteticAssignTurnTypes(rs, mainLaneType, roads, true)
			synteticAssignTurnTypes(rs, mainLaneType, roads, false)
			// sort important last
			roads.sortWith { o1, o2 ->
				if (o1.speakPriority == o2.speakPriority) {
					-o1.lanes.compareTo(o2.lanes)
				} else {
					-o1.speakPriority.compareTo(o2.speakPriority)
				}
			}
			for (i in roads) {
				var sumLanes = 0
				for (l in roads) {
					sumLanes += l.lanes
				}
				if (sumLanes < 2 * lanes.size) {
					// max 2 attached per lane is enough
					break
				}
				i.lanes = 1 // if not enough reset to 1 lane
			}

			// active lanes
			val startActive = max(0, if (ltr) 0 else lanes.size - mainType.lanes)
			val endActive = minOf(lanes.size, startActive + mainType.lanes) - 1
			for (i in startActive..endActive) {
				lanes[i] = (mainType.turnType shl 1) + 1
			}
			var ind = 0
			for (i in rs.leftLanesInfo) {
				var k = 0
				while (k < i.lanes && ind <= startActive) {
					if (lanes[ind] == 0) {
						lanes[ind] = i.turnType shl 1
					} else if (TurnType.getSecondaryTurn(lanes[ind]) == 0) {
						TurnType.setSecondaryTurn(lanes, ind, i.turnType)
					} else {
						TurnType.setTertiaryTurn(lanes, ind, i.turnType)
					}
					k++
					ind++
				}
			}
			ind = lanes.size - 1
			for (i in rs.rightLanesInfo) {
				var k = 0
				while (k < i.lanes && ind >= endActive) {
					if (lanes[ind] == 0) {
						lanes[ind] = i.turnType shl 1
					} else if (TurnType.getSecondaryTurn(lanes[ind]) == 0) {
						TurnType.setSecondaryTurn(lanes, ind, i.turnType)
					} else {
						TurnType.setTertiaryTurn(lanes, ind, i.turnType)
					}
					k++
					ind--
				}
			}
			// Fill All left empty slots with inactive C
			for (i in lanes.indices) {
				if (lanes[i] == 0) {
					lanes[i] = TurnType.C shl 1
				}
			}
		}

		// Set properties for the TurnType object
		t.isSkipToSpeak = !rs.speak
		t.lanes = lanes
		return t
	}

	/**
	 * The single lane of a road that has only one, showing the turn taken as its primary arrow and
	 * up to two of the roads left behind as the others.
	 */
	private fun createCombinedTurnTypeForSingleLane(rs: RoadSplitStructure, currentDeviation: Double): IntArray {
		val attachedAngles = ArrayList<Double>()
		attachedAngles.add(currentDeviation)
		for (l in rs.leftLanesInfo) {
			attachedAngles.add(l.attachedAngle)
		}
		for (l in rs.rightLanesInfo) {
			attachedAngles.add(l.attachedAngle)
		}
		attachedAngles.sortWith { c1, c2 -> c2.compareTo(c1) }

		val size = attachedAngles.size
		val allStraight = rs.allAreStraight()
		val lanes = IntArray(1)
		var extraLanes = 0
		var prevAngle = Double.NaN
		// iterate from left to right turns
		var prevTurn = 0
		for (i in 0 until size) {
			val angle = attachedAngles[i]
			if (!prevAngle.isNaN() && angle == prevAngle) {
				continue
			}
			prevAngle = angle
			var turn: Int
			if (allStraight) {
				// create fork intersection
				turn = if (i == 0) {
					TurnType.KL
				} else if (i == size - 1) {
					TurnType.KR
				} else {
					TurnType.C
				}
			} else {
				turn = getTurnByAngle(angle)
				if (prevTurn > 0 && prevTurn == turn) {
					turn = TurnType.getNext(turn)
				}
			}
			prevTurn = turn
			if (angle == currentDeviation) {
				TurnType.setPrimaryTurn(lanes, 0, turn)
			} else {
				if (extraLanes++ == 0) {
					TurnType.setSecondaryTurn(lanes, 0, turn)
				} else {
					TurnType.setTertiaryTurn(lanes, 0, turn)
					// if (extraLanes > 2): we don't have enough space to display
				}
			}
		}
		lanes[0] = lanes[0] or 1
		return lanes
	}

	// ---- splitting the way java's String.split does ----

	/**
	 * `s.split(delimiter)` the way java's `split(regex, -1)` does it: every part is kept, trailing
	 * empty ones included. Kotlin's own split already behaves this way; the name is here so the two
	 * shapes below cannot be mixed up.
	 */
	private fun splitKeepingEmpty(s: String, delimiter: String): List<String> = s.split(delimiter)

	/**
	 * `s.split(delimiter)` the way java's `split(regex)` does it with the default limit: trailing
	 * empty parts are dropped, except that a string with no delimiter in it comes back whole even
	 * when it is empty. Kotlin's split keeps the trailing empties, so "left;" would gain a lane
	 * that java never saw.
	 */
	internal fun splitDroppingTrailingEmpty(s: String, delimiter: String): List<String> {
		val parts = s.split(delimiter)
		if (parts.size == 1) {
			return parts
		}
		var end = parts.size
		while (end > 0 && parts[end - 1].isEmpty()) {
			end--
		}
		return parts.subList(0, end)
	}

	/** One manoeuvre's lanes, split into the active run and the rest, for [mergeTurnLanes]. */
	private class MergeTurnLaneTurn(segment: RouteSegmentResult) {
		val turn: TurnType? = segment.getTurnType()
		val originalLanes: IntArray?
		val disabledLanes: IntArray?
		var activeStartIndex = -1
		var activeEndIndex = -1
		var activeLen = 0

		init {
			originalLanes = turn?.lanes
			val original = originalLanes
			if (original != null) {
				val disabled = IntArray(original.size)
				for (i in original.indices) {
					val ln = original[i]
					disabled[i] = ln and 1.inv()
					if ((ln and 1) > 0) {
						if (activeStartIndex == -1) {
							activeStartIndex = i
						}
						activeEndIndex = i
						activeLen++
					}
				}
				disabledLanes = disabled
			} else {
				disabledLanes = null
			}
		}

		fun isActiveTurnMostLeft(): Boolean = activeStartIndex == 0

		fun isActiveTurnMostRight(): Boolean = activeEndIndex == originalLanes!!.size - 1
	}
}
