package net.osmand.lint

import com.android.tools.lint.checks.infrastructure.LintDetectorTest

class PluginIsolationDetectorTest : LintDetectorTest() {

	override fun getDetector() = PluginIsolationDetector()

	override fun getIssues() = listOf(PluginIsolationDetector.ISSUE)

	fun testPluginImports() {
		lint().allowMissingSdk().files(
			java("package net.osmand.plus.plugins.srtm; public class SRTMPlugin { public static final String TERRAIN = \"\"; }"),
			java("package net.osmand.plus.plugins.externalsensors; public class SensorState {}"),
			java("package net.osmand.plus.plugins.custom; public class CustomOsmandPlugin {}"),
			// allowed: the plugin registry, and a plugin's own classes
			java("package net.osmand.plus.plugins; import net.osmand.plus.plugins.srtm.SRTMPlugin; class PluginsHelper {}"),
			java("package net.osmand.plus.plugins.srtm.ui; import net.osmand.plus.plugins.srtm.SRTMPlugin; class TerrainFragment {}"),
			java(
				"""
				package net.osmand.plus.views;

				import static net.osmand.plus.plugins.srtm.SRTMPlugin.TERRAIN;

				import net.osmand.plus.plugins.custom.CustomOsmandPlugin;
				import net.osmand.plus.plugins.srtm.SRTMPlugin;

				class MapLayers {}
				"""
			).indented(),
			kotlin(
				"""
				package net.osmand.plus.plugins.odb

				import net.osmand.plus.plugins.externalsensors.SensorState

				class OBDTextWidget
				"""
			).indented()
		).run().expect(
			"""
			src/net/osmand/plus/views/MapLayers.java:3: Warning: Core code uses TERRAIN of the srtm plugin: add an OsmandPlugin hook instead [PluginIsolation]
			import static net.osmand.plus.plugins.srtm.SRTMPlugin.TERRAIN;
			~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~
			src/net/osmand/plus/views/MapLayers.java:6: Warning: Core code uses SRTMPlugin of the srtm plugin: add an OsmandPlugin hook instead [PluginIsolation]
			import net.osmand.plus.plugins.srtm.SRTMPlugin;
			~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~
			src/net/osmand/plus/plugins/odb/OBDTextWidget.kt:3: Warning: The odb plugin uses SensorState of the externalsensors plugin: add an OsmandPlugin hook instead [PluginIsolation]
			import net.osmand.plus.plugins.externalsensors.SensorState
			~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~
			0 errors, 3 warnings
			"""
		)
	}
}
