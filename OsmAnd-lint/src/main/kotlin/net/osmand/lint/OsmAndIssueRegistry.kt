package net.osmand.lint

import com.android.tools.lint.client.api.IssueRegistry
import com.android.tools.lint.client.api.Vendor
import com.android.tools.lint.detector.api.CURRENT_API

class OsmAndIssueRegistry : IssueRegistry() {
	override val issues = listOf(PluginIsolationDetector.ISSUE)
	override val api = CURRENT_API
	override val vendor = Vendor(vendorName = "OsmAnd", feedbackUrl = "https://github.com/osmandapp/OsmAnd-Issues/issues")
}
