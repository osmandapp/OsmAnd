package net.osmand.test.junit

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import net.osmand.plus.OsmandApplication
import net.osmand.plus.Version
import net.osmand.plus.inapp.InAppPurchaseUtils
import net.osmand.test.junit.InAppPurchaseUtilsTest.Purchase.*
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.TimeUnit

/**
 * What each purchase unlocks; the checks only OR purchases, so one purchase at a time covers every combination.
 * Run it on gplayFree (free app) and androidFull (OsmAnd+ app, developer build: every is*Available is true).
 */
@RunWith(AndroidJUnit4::class)
class InAppPurchaseUtilsTest {

	enum class Purchase { NONE, FULL_VERSION, LIVE_UPDATES, MAPS_PLUS, PRO, PRO_PROMO, MAPPER, CONTOUR_LINES, DEPTH_CONTOURS }

	private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as OsmandApplication
	private val settings = app.settings
	private val flags = mapOf(
		FULL_VERSION to settings.FULL_VERSION_PURCHASED,
		LIVE_UPDATES to settings.LIVE_UPDATES_PURCHASED,
		MAPS_PLUS to settings.OSMAND_MAPS_PURCHASED,
		PRO to settings.OSMAND_PRO_PURCHASED,
		PRO_PROMO to settings.BACKUP_PURCHASE_ACTIVE,
		CONTOUR_LINES to settings.CONTOUR_LINES_PURCHASED,
		DEPTH_CONTOURS to settings.DEPTH_CONTOURS_PURCHASED
	)
	private val mapperExpireTime = settings.MAPPER_LIVE_UPDATES_EXPIRE_TIME
	private val proFeatures = listOf(
		InAppPurchaseUtils::isProWidgetsAvailable, InAppPurchaseUtils::is3dMapsAvailable,
		InAppPurchaseUtils::isWeatherAvailable, InAppPurchaseUtils::isColoringTypeAvailable,
		InAppPurchaseUtils::isGradientEditorAvailable, InAppPurchaseUtils::isVehicleMetricsAvailable
	)
	private val paidFeatures = listOf(
		InAppPurchaseUtils::isAstronomyAvailable, InAppPurchaseUtils::isGridColorAvailable,
		InAppPurchaseUtils::isBuildingsCustomColorAvailable, InAppPurchaseUtils::isCustomWidgetBackgroundColorAvailable
	)
	private var savedFlags = emptyMap<Purchase, Boolean>()
	private var savedMapperExpireTime = 0L

	@Before
	fun setUp() {
		savedFlags = flags.mapValues { it.value.get() }
		savedMapperExpireTime = mapperExpireTime.get()
	}

	@After
	fun tearDown() {
		savedFlags.forEach { (purchase, value) -> flags.getValue(purchase).set(value) }
		mapperExpireTime.set(savedMapperExpireTime)
	}

	@Test
	fun eachPurchaseUnlocksItsFeatures() {
		val plusApp = !Version.isFreeVersion(app)
		val devBuild = Version.isDeveloperBuild(app)
		val brand = InAppPurchaseUtils.isBrandPromoAvailable(app)
		val mismatches = mutableListOf<String>()
		for (purchase in Purchase.entries) {
			flags.forEach { (flagPurchase, flag) -> flag.set(flagPurchase == purchase) }
			mapperExpireTime.set(if (purchase == MAPPER) System.currentTimeMillis() + TimeUnit.DAYS.toMillis(1) else 0L)

			val pro = purchase == PRO || purchase == PRO_PROMO
			val liveUpdates = pro || brand || purchase == LIVE_UPDATES || purchase == MAPPER
			val subscribed = liveUpdates || purchase == MAPS_PLUS
			val fullVersion = plusApp || purchase == FULL_VERSION
			val paid = fullVersion || subscribed

			fun expect(check: String, actual: Boolean, expected: Boolean) {
				if (actual != expected) mismatches += "$purchase: $check is $actual"
			}
			expect("hasFullVersion", InAppPurchaseUtils.hasFullVersion(app), fullVersion)
			expect("hasOsmAndPro", InAppPurchaseUtils.hasOsmAndPro(app), pro)
			expect("hasPaidVersion", InAppPurchaseUtils.hasPaidVersion(app), paid)
			expect("isBackupAvailable", InAppPurchaseUtils.isBackupAvailable(app), pro)
			expect("isFullVersionAvailable", InAppPurchaseUtils.isFullVersionAvailable(app), devBuild || purchase == FULL_VERSION)
			expect("isMapsPlusAvailable", InAppPurchaseUtils.isMapsPlusAvailable(app), devBuild || purchase == MAPS_PLUS)
			expect("isOsmAndProAvailable", InAppPurchaseUtils.isOsmAndProAvailable(app), devBuild || pro)
			expect("isLiveUpdatesAvailable", InAppPurchaseUtils.isLiveUpdatesAvailable(app), devBuild || liveUpdates)
			expect("isSubscribedToAny", InAppPurchaseUtils.isSubscribedToAny(app), devBuild || subscribed)
			expect("isPaidVersion", InAppPurchaseUtils.isPaidVersion(app), devBuild || paid)
			proFeatures.forEach { expect(it.name, it(app), devBuild || pro || brand) }
			paidFeatures.forEach { expect(it.name, it(app), devBuild || paid) }
			expect("isContourLinesAvailable", InAppPurchaseUtils.isContourLinesAvailable(app), devBuild || paid || purchase == CONTOUR_LINES)
			expect("isDepthContoursAvailable", InAppPurchaseUtils.isDepthContoursAvailable(app), devBuild || paid || purchase == DEPTH_CONTOURS)
		}
		assertTrue("plusApp=$plusApp devBuild=$devBuild brand=$brand\n" + mismatches.joinToString("\n"), mismatches.isEmpty())
	}
}
