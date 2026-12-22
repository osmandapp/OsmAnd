package net.osmand.plus.measurementtool.command

import androidx.test.ext.junit.runners.AndroidJUnit4
import net.osmand.plus.measurementtool.MeasurementToolLayer
import net.osmand.plus.measurementtool.command.MeasurementModeCommand.MeasurementCommandType
import net.osmand.test.common.AndroidTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MeasurementCommandManagerTest : AndroidTest() {

	private class FakeCommand(
		layer: MeasurementToolLayer,
		private val executes: Boolean,
		private val updates: Boolean
	) : MeasurementModeCommand(layer) {

		override fun execute(): Boolean {
			return executes
		}

		override fun update(command: Command): Boolean {
			return updates
		}

		override fun undo() {
		}

		override fun redo() {
		}

		override fun getType(): MeasurementCommandType {
			return MeasurementCommandType.ADD_POINT
		}
	}

	@Test
	fun listenerRunsOnceAfterEveryChangeOnly() {
		val layer = app.osmandMap.mapLayers.measurementToolLayer
		val manager = MeasurementCommandManager()
		var changes = 0
		manager.setChangeListener { changes++ }

		assertFalse(manager.execute(FakeCommand(layer, executes = false, updates = false)))
		assertNull(manager.undo())
		assertNull(manager.redo())
		assertEquals(0, changes)

		assertTrue(manager.execute(FakeCommand(layer, executes = true, updates = true)))
		assertEquals(1, changes)
		assertTrue(manager.update(FakeCommand(layer, executes = true, updates = false)))
		assertEquals(2, changes)
		assertNotNull(manager.undo())
		assertEquals(3, changes)
		assertNotNull(manager.redo())
		assertEquals(4, changes)

		assertTrue(manager.execute(FakeCommand(layer, executes = true, updates = false)))
		assertEquals(5, changes)
		assertFalse(manager.update(FakeCommand(layer, executes = true, updates = false)))
		assertEquals(5, changes)

		manager.setChangeListener(null)
		assertNotNull(manager.undo())
		assertEquals(5, changes)
	}
}
