package net.osmand.plus.routing

import net.osmand.router.GeneralRouter.HAZMAT_CATEGORY
import net.osmand.router.GeneralRouter.HAZMAT_CATEGORY_USA_PREFIX
import net.osmand.router.GeneralRouter.RoutingParameter

internal class HazmatParameterFilter(
	private val parameters: Map<String, RoutingParameter>,
	private val usRegion: Boolean,
	private val adrEnabled: Boolean
) {

	fun applyTo(values: MutableMap<String, String>) {
		if (shouldUseUsClasses()) {
			values.remove(HAZMAT_CATEGORY)
			return
		}

		values.keys.removeAll(::isUsClass)
		if (adrEnabled) return

		val defaultCategory = parameters[HAZMAT_CATEGORY]?.defaultNumeric ?: return
		// The default also represents ADR A. Route links can supply B–E without the enabled flag.
		if (values[HAZMAT_CATEGORY]?.toDoubleOrNull() == defaultCategory) {
			values.remove(HAZMAT_CATEGORY)
		}
	}

	// A custom router may offer only ADR, even in the US.
	private fun shouldUseUsClasses() = usRegion && parameters.keys.any(::isUsClass)

	private fun isUsClass(id: String) = id.startsWith(HAZMAT_CATEGORY_USA_PREFIX)
}
