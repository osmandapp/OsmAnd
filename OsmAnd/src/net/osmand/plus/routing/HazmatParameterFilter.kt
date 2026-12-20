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
		if (!isAdrActive(values[HAZMAT_CATEGORY])) {
			values.remove(HAZMAT_CATEGORY)
		}
	}

	fun hasRegionDependentRestrictions(getValue: (RoutingParameter) -> String?): Boolean {
		if (!supportsUsClasses()) return false

		val category = parameters[HAZMAT_CATEGORY]?.let(getValue)
		if (isAdrActive(category)) return true

		return parameters.values.any { isUsClass(it.id) && getValue(it) != null }
	}

	private fun isAdrActive(value: String?): Boolean {
		if (value == null) return false
		if (adrEnabled) return true

		// The default also represents ADR A. Route links can supply B–E without the enabled flag.
		val defaultCategory = parameters[HAZMAT_CATEGORY]?.defaultNumeric ?: return true
		return value.toDoubleOrNull() != defaultCategory
	}

	// A custom router may offer only ADR, even in the US.
	private fun shouldUseUsClasses() = usRegion && supportsUsClasses()

	private fun supportsUsClasses() = parameters.keys.any(::isUsClass)

	private fun isUsClass(id: String) = id.startsWith(HAZMAT_CATEGORY_USA_PREFIX)
}
