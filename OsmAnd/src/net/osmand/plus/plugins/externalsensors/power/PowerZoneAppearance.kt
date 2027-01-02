package net.osmand.plus.plugins.externalsensors.power

import androidx.annotation.ColorRes
import net.osmand.plus.R
import net.osmand.shared.power.PowerZone

@get:ColorRes
val PowerZone.colorId: Int
	get() = when (this) {
		PowerZone.RECOVERY -> R.color.power_zone_recovery
		PowerZone.ENDURANCE -> R.color.power_zone_endurance
		PowerZone.TEMPO -> R.color.power_zone_tempo
		PowerZone.THRESHOLD -> R.color.power_zone_threshold
		PowerZone.VO2_MAX -> R.color.power_zone_vo2_max
		PowerZone.ANAEROBIC -> R.color.power_zone_anaerobic
		PowerZone.SPRINT -> R.color.power_zone_sprint
	}
