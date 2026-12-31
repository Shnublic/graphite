package io.github.shnublic.grafit

import org.junit.Assert.*
import org.junit.Test

class SpotTest {
    private val light = Spot()

    @Test fun penHoverAndExitComeToRest() {
        light.aim(70f,80f,true)
        repeat(30) { light.advance(8f,1000,true) }
        assertEquals(.6f,light.strength,0f)
        light.aim(71f,80f,false)
        repeat(30) { light.advance(8f,1000,true) }
        assertEquals(70f,light.x,0f)
        assertEquals(1f,light.strength,0f)
        light.leave()
        assertTrue(light.advance(16f,1000,true))
        assertTrue(light.strength in .7f.. .9f)
        repeat(50) { light.advance(8f,1000,true) }
        assertFalse(light.advance(8f,1000,true))
        assertEquals(0f,light.strength,0f)
    }

    @Test fun smoothAtBothRefreshRatesAndSnapAcrossLines() {
        fun sample(period: Int): Float {
            light.aim(100f,0f,false)
            light.advance(0f,1000,false)
            light.aim(300f,0f,false)
            repeat(32/period) { light.advance(period.toFloat(),1000,true) }
            return light.x
        }
        assertEquals(sample(16),sample(8),.001f)
        assertTrue(light.x in 250f..290f)
        light.aim(850f,300f,false)
        assertFalse(light.advance(8f,1000,true))
        assertEquals(850f,light.x,0f)
    }

    @Test fun reducedMotionDoesNotQueueMoreFrames() {
        light.aim(300f,500f,false)
        assertFalse(light.advance(8f,1000,false))
        assertEquals(500f,light.y,0f)
        assertEquals(1f,light.strength,0f)
        light.leave()
        assertFalse(light.advance(8f,1000,false))
        assertEquals(0f,light.strength,0f)
    }
}
