package net.osmand.plus.track

import net.osmand.plus.helpers.MapDisplayPositionManager.ICoveredScreenRectProvider
import net.osmand.shared.data.KQuadRect

interface TrackMapSyncClient : ICoveredScreenRectProvider {

	fun getMapSyncTarget(): KQuadRect?

	fun onSyncRequested()
}
