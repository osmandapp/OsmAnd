package net.osmand.plus.settings.datausage

import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.content.Context
import android.net.ConnectivityManager
import android.os.Process
import net.osmand.PlatformUtil
import net.osmand.plus.OsmandApplication
import net.osmand.plus.settings.backend.preferences.CommonPreference
import net.osmand.shared.api.DataUsageGroup
import net.osmand.shared.api.NetworkTrafficMeter
import net.osmand.util.Algorithms
import org.json.JSONObject
import java.io.File
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLongArray

/**
 * Data usage of OsmAnd's online features: counts the bytes of every request per [DataUsageGroup]
 * and per day (kept for [KEEP_DAYS] days), and holds the switches that turn a group,
 * or all online access, off.
 */
class DataUsage(private val app: OsmandApplication) : NetworkTrafficMeter {

	class Usage(val total: Long, val mobile: Long)

	private class Day(val epochDay: Long) {
		val total = AtomicLongArray(GROUPS.size)
		val mobile = AtomicLongArray(GROUPS.size)
	}

	private val settings = app.settings
	private val file = File(app.filesDir, FILE_NAME)
	private val days = ConcurrentHashMap<Long, Day>()
	private val ioExecutor = Executors.newSingleThreadScheduledExecutor()
	private val saveScheduled = AtomicBoolean()

	@Volatile private var dirty = false
	@Volatile private var meteredCheckTime = 0L
	@Volatile private var metered = false

	/** When counting started (first start with this feature, or the last reset). */
	@Volatile var trackingSince = System.currentTimeMillis()
		private set

	@JvmField
	val OFFLINE_MODE: CommonPreference<Boolean> =
		settings.registerBooleanPreference("data_usage_offline_mode", false).makeGlobal().makeShared()

	private val allowPreferences: Map<DataUsageGroup, CommonPreference<Boolean>> = GROUPS.associateWith {
		settings.registerBooleanPreference("data_usage_allow_${it.id}", true).makeGlobal().makeShared()
	}

	init {
		load()
	}

	fun getAllowPreference(group: DataUsageGroup): CommonPreference<Boolean> = allowPreferences.getValue(group)

	override fun isAllowed(group: DataUsageGroup): Boolean =
		!OFFLINE_MODE.get() && getAllowPreference(group).get()

	override fun onTraffic(group: DataUsageGroup, receivedBytes: Long, sentBytes: Long) {
		val bytes = receivedBytes + sentBytes
		if (bytes <= 0) {
			return
		}
		val now = System.currentTimeMillis()
		val day = days.getOrPut(epochDay(now)) { Day(epochDay(now)) }
		day.total.addAndGet(group.ordinal, bytes)
		if (isMetered(now)) {
			day.mobile.addAndGet(group.ordinal, bytes)
		}
		dirty = true
		if (saveScheduled.compareAndSet(false, true)) {
			ioExecutor.schedule({
				saveScheduled.set(false)
				save()
			}, SAVE_DELAY_MS, TimeUnit.MILLISECONDS)
		}
	}

	/** Usage of one group, or of all groups for a null group, over the last [periodDays] days including today. */
	fun getUsage(group: DataUsageGroup?, periodDays: Int): Usage {
		val from = epochDay(System.currentTimeMillis()) - periodDays + 1
		var total = 0L
		var mobile = 0L
		for (day in days.values) {
			if (day.epochDay < from) {
				continue
			}
			for (g in GROUPS) {
				if (group == null || group == g) {
					total += day.total[g.ordinal]
					mobile += day.mobile[g.ordinal]
				}
			}
		}
		return Usage(total, mobile)
	}

	/**
	 * All traffic of the app's uid as Android counts it (headers, TLS, the native map engine and
	 * WebView included), or null when the system does not give it. Runs a binder query: call off the UI thread.
	 */
	fun getSystemUsage(start: Long, end: Long): Usage? {
		val manager = app.getSystemService(Context.NETWORK_STATS_SERVICE) as? NetworkStatsManager ?: return null
		return try {
			val wifi = queryUid(manager, ConnectivityManager.TYPE_WIFI, start, end)
			val mobile = queryUid(manager, ConnectivityManager.TYPE_MOBILE, start, end)
			Usage(wifi + mobile, mobile)
		} catch (e: Exception) {
			LOG.warn("Cannot read system network stats: ${e.message}")
			null
		}
	}

	/** System usage of the last 7 and 30 days, and since [trackingSince]; the callback runs on the UI thread. */
	fun loadSystemUsage(callback: (week: Usage?, month: Usage?, sinceTracking: Usage?) -> Unit) {
		ioExecutor.execute {
			val now = System.currentTimeMillis()
			val week = getSystemUsage(now - 7 * DAY_MS, now)
			val month = getSystemUsage(now - 30 * DAY_MS, now)
			val sinceTracking = getSystemUsage(trackingSince, now)
			app.runInUIThread { callback(week, month, sinceTracking) }
		}
	}

	/** Everything counted by OsmAnd since [trackingSince]. */
	fun getTrackedTotal(): Long = getUsage(null, KEEP_DAYS + 1).total

	fun reset() {
		days.clear()
		trackingSince = System.currentTimeMillis()
		dirty = true
		ioExecutor.execute { save() }
	}

	private fun queryUid(manager: NetworkStatsManager, type: Int, start: Long, end: Long): Long {
		var bytes = 0L
		manager.queryDetailsForUid(type, null, start, end, Process.myUid()).use { stats ->
			val bucket = NetworkStats.Bucket()
			while (stats.hasNextBucket()) {
				stats.getNextBucket(bucket)
				bytes += bucket.rxBytes + bucket.txBytes
			}
		}
		return bytes
	}

	private fun isMetered(now: Long): Boolean {
		if (now - meteredCheckTime > METERED_CHECK_MS) {
			meteredCheckTime = now
			val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
			metered = cm?.isActiveNetworkMetered ?: false
		}
		return metered
	}

	private fun epochDay(time: Long): Long = (time + TimeZone.getDefault().getOffset(time)) / DAY_MS

	@Synchronized
	private fun save() {
		if (!dirty) {
			return
		}
		dirty = false
		val oldest = epochDay(System.currentTimeMillis()) - KEEP_DAYS
		days.keys.removeAll { it < oldest }
		val json = JSONObject()
		json.put(SINCE_KEY, trackingSince)
		for (day in days.values) {
			val total = JSONObject()
			val mobile = JSONObject()
			for (g in GROUPS) {
				day.total[g.ordinal].takeIf { it > 0 }?.let { total.put(g.id, it) }
				day.mobile[g.ordinal].takeIf { it > 0 }?.let { mobile.put(g.id, it) }
			}
			json.put(day.epochDay.toString(), JSONObject().put("total", total).put("mobile", mobile))
		}
		try {
			val tmp = File(file.parentFile, "$FILE_NAME.tmp")
			tmp.writeText(json.toString())
			tmp.renameTo(file)
		} catch (e: Exception) {
			LOG.error("Cannot save data usage", e)
		}
	}

	private fun load() {
		if (!file.exists()) {
			dirty = true
			ioExecutor.execute { save() }
			return
		}
		try {
			val json = JSONObject(file.readText())
			trackingSince = json.optLong(SINCE_KEY, trackingSince)
			for (key in json.keys()) {
				val epochDay = Algorithms.parseLongSilently(key, -1)
				if (epochDay < 0) {
					continue
				}
				val day = Day(epochDay)
				val obj = json.getJSONObject(key)
				readGroups(obj.optJSONObject("total"), day.total)
				readGroups(obj.optJSONObject("mobile"), day.mobile)
				days[epochDay] = day
			}
		} catch (e: Exception) {
			LOG.error("Cannot read data usage", e)
		}
	}

	private fun readGroups(obj: JSONObject?, into: AtomicLongArray) {
		obj ?: return
		for (key in obj.keys()) {
			DataUsageGroup.ofId(key)?.let { into.set(it.ordinal, obj.optLong(key)) }
		}
	}

	companion object {
		private val LOG = PlatformUtil.getLog(DataUsage::class.java)
		private val GROUPS = DataUsageGroup.entries
		private const val FILE_NAME = "data_usage.json"
		private const val SINCE_KEY = "since"
		private const val KEEP_DAYS = 31
		private const val DAY_MS = 24 * 60 * 60 * 1000L
		private const val SAVE_DELAY_MS = 10_000L
		private const val METERED_CHECK_MS = 10_000L
	}
}
