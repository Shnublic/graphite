package io.github.shnublic.grafit

import org.junit.Assert.*
import org.junit.Test

class PenGateTest {
    @Test fun palmBeforeDuringAndAfterStroke() {
        val gate = PenGate()
        assertFalse(gate.start(0, false))
        assertTrue(gate.start(8, true))
        assertFalse(gate.start(9, false))
        assertFalse(gate.finish(0))
        assertEquals(8, gate.id)
        assertTrue(gate.finish(8))
        assertFalse(gate.finish(9))
        assertTrue(gate.start(3, true))
        gate.reset()
        assertFalse(gate.finish(3))
        assertTrue(gate.start(3, true))
    }

    @Test fun sideButtonOverridesEitherSelectedTip() {
        assertEquals(ContactTool.PENCIL,ContactTool.select(false,false))
        assertEquals(ContactTool.STUMP,ContactTool.select(false,true))
        assertEquals(ContactTool.ERASER,ContactTool.select(true,false))
        assertEquals(ContactTool.ERASER,ContactTool.select(true,true))
    }
}
