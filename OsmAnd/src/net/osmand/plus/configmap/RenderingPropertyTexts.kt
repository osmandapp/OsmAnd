package net.osmand.plus.configmap

import android.content.Context
import net.osmand.plus.utils.AndroidUtils
import net.osmand.render.RenderingRuleProperty
import net.osmand.render.RenderingRuleProperty.PropertyValue
import net.osmand.render.RenderingRuleProperty.ValueGroup

/**
 * Texts of a map style property whose values the style explains (renderingPropertyValue).
 * Each text is the translation of rendering_attr_<attr>_value_<value>_name / _description (the
 * default value "" uses defaultValueDescription as <value>), or the English text of the style.
 * A value without a name in the style takes the common rendering_value_<value>_name.
 */
class RenderingPropertyTexts(private val ctx: Context, private val property: RenderingRuleProperty) {

	private val attr: String = property.attrName

	fun getTitle(): String =
		AndroidUtils.getRenderingStringPropertyName(ctx, attr, property.name)

	fun getDescription(): String? =
		AndroidUtils.getStringByProperty(ctx, "rendering_attr_${attr}_description")
			?: property.description

	fun getValues(): List<PropertyValue> = property.valueGroups.flatMap { it.values }

	/** The value the setting holds; a value the style no longer has falls back to the default. */
	fun getValue(stored: String?): PropertyValue? {
		val values = getValues()
		return values.firstOrNull { it.value == (stored ?: "") } ?: values.firstOrNull()
	}

	fun getName(value: PropertyValue): String =
		translation(value, "name")
			?: value.name
			?: AndroidUtils.getRenderingStringPropertyValue(ctx, valueKey(value))

	fun getDescription(value: PropertyValue): String? =
		translation(value, "description") ?: value.description

	fun getName(group: ValueGroup): String? =
		group.id?.let { AndroidUtils.getStringByProperty(ctx, "rendering_attr_${attr}_group_${it}_name") }
			?: group.name

	fun getFooter(group: ValueGroup): String? =
		group.id?.let { AndroidUtils.getStringByProperty(ctx, "rendering_attr_${attr}_group_${it}_description") }
			?: group.footer

	private fun translation(value: PropertyValue, suffix: String): String? =
		AndroidUtils.getStringByProperty(ctx, "rendering_attr_${attr}_value_${valueKey(value)}_$suffix")

	private fun valueKey(value: PropertyValue): String =
		value.value.ifEmpty { property.defaultValueDescription ?: "default" }.replace(Regex("\\s+"), "_")
}
