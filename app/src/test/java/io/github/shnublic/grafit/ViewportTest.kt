package io.github.shnublic.grafit

import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random
import android.view.MotionEvent.*

class ViewportTest {
    private val page = Viewport().apply { resize(1440,3120) }
    private fun near(a: Float, b: Float) = assertEquals(a,b,.002f)

    @Test fun pinchPinsOriginalAnchorAtNewCentroid() {
        page.move(620f,1300f,560f,1320f,2f)
        near(620f, (560f-page.x)/page.zoom)
        near(1300f, (1320f-page.y)/page.zoom)
        page.move(560f,1320f,710f,1000f,1.5f)
        near(620f, (710f-page.x)/page.zoom)
        near(1300f, (1000f-page.y)/page.zoom)
        near(3f,page.zoom)
        page.move(710f,1000f,760f,1300f,1f)
        near(620f,(760f-page.x)/3)
        near(1300f,(1300f-page.y)/3)
    }

    @Test fun controlsAndFitReturnToExactIdentity() {
        repeat(30) { page.step(true) }
        near(4f,page.zoom)
        repeat(30) { page.step(false) }
        near(.75f,page.zoom)
        assertFalse(page.contains(0f,0f))
        assertTrue(page.contains(720f,1560f))
        page.fit()
        assertTrue(page.contains(0f,0f))
        near(1f,page.zoom)
        near(0f,page.x)
        near(0f,page.y)
        page.step(true)
        page.step(false)
        near(0f,page.x)
        near(0f,page.y)
    }

    @Test fun clampAndRoundTrip() {
        val rand = Random(3217)
        repeat(10000) {
            val x = rand.nextFloat()*page.width
            val y = rand.nextFloat()*page.height
            page.move(x,y,x+rand.nextInt(-500,501),y+rand.nextInt(-700,701),
                .5f+rand.nextFloat()*1.25f)
            assertTrue(page.zoom in .75f..4f)
            fun checkAxis(offset: Float, extent: Float, p: Float) {
                val range = extent*(1f-page.zoom)
                assertTrue(offset in minOf(0f,range)..maxOf(0f,range))
                val stored = (p-offset)/page.zoom
                near(p, stored*page.zoom+offset)
            }
            checkAxis(page.x,page.width,x)
            checkAxis(page.y,page.height,y)
        }
    }

    @Test fun immersiveKeepsDocumentAndCamera() {
        page.move(600f,1000f,725f,1350f,2.5f)
        val x = page.x
        val y = page.y
        repeat(30) {
            page.resize(1440,3456)
            near(1440f,page.width)
            near(3120f,page.height)
            near(2.5f,page.scale)
            near((1560f-y)/2.5f,(1728f-page.y)/page.scale)
            page.resize(1440,3120)
            near(x,page.x)
            near(y,page.y)
        }
        page.resize(720,1800)
        near(1.25f,page.scale)
        near((720f-x)/2.5f,(360f-page.x)/page.scale)
        page.fit()
        near(.5f,page.scale)
        near(120f,page.y)
        assertFalse(page.contains(360f,119f))
        page.resize(1440,3120)
        near(0f,page.x)
        near(0f,page.y)
    }

    @Test fun panAtEdgeDoesNotJumpWhenBarsReturn() {
        page.resize(1440,3456)
        page.move(720f,1728f,720f,2000f,1f)
        near(168f,page.y)
        page.move(720f,1728f,720f,10000f,3f)
        near(168f,page.y)
        page.resize(1440,3120)
        near(0f,page.y)
        near(3f,page.zoom)
    }

    @Test fun originalPixelsUnlessOutputExceedsBudget() {
        assertEquals(1f,exportScale(1440,3120),0f)
        for ((w,h) in listOf(8192 to 8192,9000 to 480,1080 to 6000,2400 to 3400)) {
            val scale = exportScale(w,h)
            assertTrue(scale > 0 && scale < 1)
            assertTrue(maxOf(w,h)*scale <= 4096f)
            assertTrue(w*scale*h*scale <= 5000001f)
        }
    }

    @Test fun toolbarOffsetPreservesPenMappingAtEveryZoom() {
        val window = Viewport().apply { resize(1440,3120,32,280) }
        val random = Random(53)
        repeat(1000) {
            val x = random.nextInt(1440).toFloat()
            val y = random.nextInt(3120).toFloat()
            val dx = random.nextInt(-200,201)
            val dy = random.nextInt(-200,201)
            val scale = random.nextInt(1,6)*.5f
            page.move(x,y,x+dx,y+dy,scale)
            window.move(x+32,y+280,x+32+dx,y+280+dy,scale)
            near(page.x,window.x-32)
            near(page.y,window.y-280)
            near((x-page.x)/page.scale,(x+32-window.x)/window.scale)
            near((y-page.y)/page.scale,(y+280-window.y)/window.scale)
        }
    }

    @Test fun fitAndZoomButtonsUsePaperCenterWithInsets() {
        page.resize(1440,3120,42,255)
        page.fit()
        assertFalse(page.contains(190f,254f))
        assertTrue(page.contains(190f,256f))
        repeat(7) {
            page.step(true)
            near(720f,(762f-page.x)/page.scale)
            near(1560f,(1815f-page.y)/page.scale)
        }
        page.fit()
        near(42f,page.x)
        near(255f,page.y)
    }

    @Test fun lampZeroRestoresLastNonzeroAfterReload() {
        val light = Lamp(35,35)
        light.set(100)
        light.set(50)
        light.set(0)
        val restored = Lamp(light.value,light.last)
        assertEquals(0,restored.value)
        restored.toggle()
        assertEquals(50,restored.value)
        restored.toggle()
        assertEquals(0,restored.value)
        restored.set(128)
        assertEquals(100,restored.value)
        restored.set(-8)
        assertEquals(0,restored.value)
        assertEquals(100,restored.last)
    }

    @Test fun twoFingersOwnPinchAndRejectMidGesturePen() {
        var frames = 0
        val nav = Navigation(page) { frames++ }
        assertFalse(nav.route(ACTION_DOWN,false,false,false))
        assertTrue(nav.route(ACTION_POINTER_DOWN,false,false,true,600f,1000f,800f,1000f))
        assertTrue(nav.route(ACTION_MOVE,false,false,true,500f,1000f,900f,1000f))
        near(2f,page.zoom)
        assertTrue(nav.route(ACTION_POINTER_DOWN,false,false,false))
        assertTrue(nav.route(ACTION_POINTER_UP,false,false,false))
        assertTrue(nav.route(ACTION_MOVE,false,false,true,400f,900f,600f,900f))
        near(2f,page.zoom)
        assertTrue(nav.route(ACTION_UP,false,false,false))
        assertEquals(1,frames)
        assertFalse(nav.route(ACTION_DOWN,false,false,false))
    }

    @Test fun palmDuringAndAfterStylusCannotPan() {
        val nav = Navigation(page) { fail("Unexpected camera motion") }
        nav.route(ACTION_DOWN,false,false,false)
        assertFalse(nav.route(ACTION_POINTER_DOWN,true,false,false))
        assertFalse(nav.route(ACTION_POINTER_UP,true,false,false))
        assertFalse(nav.route(ACTION_MOVE,false,false,true,10f,40f,300f,40f))
        assertFalse(nav.route(ACTION_MOVE,false,false,true,15f,40f,800f,40f))
        assertFalse(nav.route(ACTION_CANCEL,false,false,false))
        assertTrue(nav.route(ACTION_POINTER_DOWN,false,true,true))
        assertTrue(nav.route(ACTION_POINTER_DOWN,false,true,false))
        assertTrue(nav.route(ACTION_CANCEL,false,false,false))
        near(1f,page.zoom)
    }
}
