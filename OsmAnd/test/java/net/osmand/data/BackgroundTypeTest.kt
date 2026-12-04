package net.osmand.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith

/**
 * ContextMenuLayer.onDraw takes the touch background of every pressed point on each frame
 * while a finger stays on the map, so it must get a shared bitmap instead of decoding a new one.
 */
@RunWith(AndroidJUnit4::class)
class BackgroundTypeTest {

	@Test
	fun touchBackgroundIsSharedBetweenCalls() {
		val context = InstrumentationRegistry.getInstrumentation().targetContext
		for (type in BackgroundType.values()) {
			for (isSmall in listOf(false, true)) {
				val bitmap = type.getTouchBackground(context, isSmall)
				assertNotNull(bitmap)
				assertSame("$type, small: $isSmall", bitmap, type.getTouchBackground(context, isSmall))
			}
		}
	}
}
