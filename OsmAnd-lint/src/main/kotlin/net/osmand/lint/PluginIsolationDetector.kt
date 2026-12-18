package net.osmand.lint

import com.android.tools.lint.client.api.UElementHandler
import com.android.tools.lint.detector.api.Category
import com.android.tools.lint.detector.api.Detector
import com.android.tools.lint.detector.api.Implementation
import com.android.tools.lint.detector.api.Issue
import com.android.tools.lint.detector.api.JavaContext
import com.android.tools.lint.detector.api.Scope
import com.android.tools.lint.detector.api.Severity
import com.android.tools.lint.detector.api.SourceCodeScanner
import org.jetbrains.uast.UElement
import org.jetbrains.uast.UImportStatement

/**
 * Warns when a file imports a class of a plugin (net.osmand.plus.plugins.<plugin>) it does not belong to.
 * PluginsHelper, right in net.osmand.plus.plugins, registers every plugin; custom and online hold the base
 * classes of custom and online plugins. .github/workflows/plugin-isolation.yml checks the same for pull requests.
 */
class PluginIsolationDetector : Detector(), SourceCodeScanner {

	override fun getApplicableUastTypes(): List<Class<out UElement>> = listOf(UImportStatement::class.java)

	override fun createUastHandler(context: JavaContext): UElementHandler = object : UElementHandler() {
		override fun visitImportStatement(node: UImportStatement) {
			val imported = node.importReference?.sourcePsi?.text?.filterNot { it.isWhitespace() } ?: return
			val plugin = pluginOf(imported) ?: return
			val filePackage = context.uastFile?.packageName ?: return
			if (filePackage == PLUGINS || filePackage == plugin || filePackage.startsWith("$plugin.")) return
			val user = pluginOf(filePackage)?.let { "The ${it.substringAfterLast('.')} plugin" } ?: "Core code"
			context.report(ISSUE, node, context.getLocation(node), "$user uses `${imported.substringAfterLast('.')}` " +
					"of the ${plugin.substringAfterLast('.')} plugin: add an `OsmandPlugin` hook instead")
		}
	}

	private fun pluginOf(name: String): String? {
		if (!name.startsWith("$PLUGINS.")) return null
		val segment = name.substring(PLUGINS.length + 1).substringBefore('.')
		return if (segment.firstOrNull()?.isLowerCase() == true && segment !in SHARED) "$PLUGINS.$segment" else null
	}

	companion object {
		private const val PLUGINS = "net.osmand.plus.plugins"
		private val SHARED = setOf("custom", "online")

		@JvmField
		val ISSUE = Issue.create(
			id = "PluginIsolation",
			briefDescription = "Code uses a plugin it does not belong to",
			explanation = "Core code must not use the classes of a plugin, nor a plugin those of another one: " +
					"otherwise a plugin cannot be added or removed without editing other code. Let the plugin " +
					"bring its behaviour through an `OsmandPlugin` hook; if the hook is missing, add it.",
			moreInfo = "https://github.com/osmandapp/OsmAnd-Issues/issues/3492",
			category = Category.CORRECTNESS,
			priority = 6,
			severity = Severity.WARNING,
			implementation = Implementation(PluginIsolationDetector::class.java, Scope.JAVA_FILE_SCOPE)
		)
	}
}
