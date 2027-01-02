package net.osmand.plus.configmap

import android.content.DialogInterface
import android.os.Bundle
import com.google.android.material.button.MaterialButton
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.settings.backend.preferences.CommonPreference
import net.osmand.plus.settings.backend.preferences.OsmandPreference

abstract class MapChoiceBottomSheet : MapPreviewBottomSheet() {

	protected lateinit var initialValues: ArrayList<String?>
		private set
	private lateinit var previewValues: ArrayList<String?>
	private var applyButton: MaterialButton? = null
	private var applied = false

	protected abstract fun getPreferences(): List<OsmandPreference<*>>

	protected abstract fun createChoiceRows()

	protected abstract fun bindRows()

	protected open fun refreshPreview(activity: MapActivity) = activity.refreshMapComplete()

	protected open fun onApplied(activity: MapActivity) {
	}

	protected open fun resetPreferences() = getPreferences().forEach { it.resetToDefault() }

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		initialValues = savedInstanceState?.getStringArrayList(INITIAL_VALUES_KEY) ?: readValues()
		previewValues = savedInstanceState?.getStringArrayList(PREVIEW_VALUES_KEY) ?: ArrayList(initialValues)
	}

	override fun onSaveInstanceState(outState: Bundle) {
		super.onSaveInstanceState(outState)
		outState.putStringArrayList(INITIAL_VALUES_KEY, initialValues)
		outState.putStringArrayList(PREVIEW_VALUES_KEY, previewValues)
	}

	override fun createRows() {
		restorePreview()
		createChoiceRows()
		applyButton = addApplyButton { apply() }
		if (isResettable()) {
			setupResetButton { preview { resetPreferences() } }
		}
		updateRows()
	}

	protected open fun isResettable(): Boolean = true

	protected fun preview(change: () -> Unit) = preview(::refreshPreview, change)

	protected fun preview(refresh: (MapActivity) -> Unit, change: () -> Unit) {
		val activity = mapActivity ?: return
		change()
		clearUnchangedDefaults()
		val values = readValues()
		if (values != previewValues) {
			previewValues = values
			refresh(activity)
		}
		updateRows()
	}

	private fun updateRows() {
		bindRows()
		applyButton?.isEnabled = previewValues != initialValues
	}

	private fun apply() {
		val activity = mapActivity ?: return
		applied = true
		onApplied(activity)
		dismiss()
	}

	override fun onStart() {
		super.onStart()
		restorePreview()
	}

	override fun onStop() {
		super.onStop()
		if (!applied && previewValues != initialValues) {
			writeValues(initialValues)
		}
	}

	override fun onDismiss(dialog: DialogInterface) {
		val activity = mapActivity
		if (!applied && activity != null && !activity.isChangingConfigurations && previewValues != initialValues) {
			previewValues = ArrayList(initialValues)
			writeValues(initialValues)
			refreshPreview(activity)
		}
		super.onDismiss(dialog)
	}

	private fun restorePreview() {
		val activity = mapActivity ?: return
		if (readValues() != previewValues) {
			writeValues(previewValues)
			refreshPreview(activity)
		}
	}

	private fun clearUnchangedDefaults() = getPreferences().forEachIndexed { index, preference ->
		if (initialValues[index] == null && preference is CommonPreference<*> && preference.isSet
			&& preference.get() == preference.defaultValue) {
			preference.resetToDefault()
		}
	}

	private fun readValues(): ArrayList<String?> =
		getPreferences().mapTo(ArrayList()) { if (it.isSet) it.asString() else null }

	private fun writeValues(values: List<String?>) =
		getPreferences().forEachIndexed { index, preference -> writeValue(preference, values[index]) }

	private fun <T> writeValue(preference: OsmandPreference<T>, value: String?) {
		if (value == null) {
			preference.resetToDefault()
		} else {
			preference.set(preference.parseString(value))
		}
	}

	companion object {
		private const val INITIAL_VALUES_KEY = "initial_values"
		private const val PREVIEW_VALUES_KEY = "preview_values"
	}
}
