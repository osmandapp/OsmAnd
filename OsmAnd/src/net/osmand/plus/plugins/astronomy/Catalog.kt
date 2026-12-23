package net.osmand.plus.plugins.astronomy

data class Catalog(
	val wid: String, // Wikipedia ID
	val name: String,
	val catalogId: String,
	val description: String? = null
)