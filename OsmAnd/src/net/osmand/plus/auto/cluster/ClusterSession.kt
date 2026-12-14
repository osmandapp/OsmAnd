package net.osmand.plus.auto.cluster

import android.content.Intent
import android.content.res.Configuration
import androidx.car.app.Screen
import androidx.car.app.Session

class ClusterSession : Session() {

	private var renderer: ClusterRenderer? = null

	override fun onCreateScreen(intent: Intent): Screen {
		renderer = ClusterRenderer(carContext, lifecycle)
		return ClusterScreen(carContext)
	}

	override fun onCarConfigurationChanged(newConfiguration: Configuration) {
		renderer?.onDarkModeChanged()
	}
}
