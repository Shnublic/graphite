package io.github.shnublic.grafit

import org.junit.Assert.*
import org.junit.Test

class EraserPressureTest {
    private val width = 128
    private val height = 64
    private fun field(stump: Boolean, source: (Int,Int) -> Int) = RubField(
        ContactGrid(width,height) { out,x,y,w,h ->
            for (j in 0 until h) for (i in 0 until w)
                out[j*TILE+i] = source(x+i,y+j) shl 24
        },stump)

    private fun RubField.planes(): Pair<IntArray,IntArray> {
        val removal = IntArray(width*height)
        val transfer = IntArray(width*height)
        val a = IntArray(TILE*TILE)
        val b = IntArray(TILE*TILE)
        for (t in tiles) {
            t.encode(a,b)
            for (j in a.indices) {
                val k = (t.top+j/TILE)*width+t.left+j%TILE
                removal[k] = a[j] ushr 24
                transfer[k] = b[j] ushr 24
            }
        }
        return removal to transfer
    }

    @Test fun cleanPaperAndStationaryStumpNeverPaint() {
        for (s in listOf(false,true)) {
            val empty = field(s) { _,_ -> 0 }
            repeat(95) { empty.stamp(10f+it,24f,12f,.8f,1f,0f) }
            assertFalse(empty.touched)
            assertEquals(0,empty.planes().second.sum())
        }
        val still = field(true) { _,_ -> 255 }
        still.stamp(44f,32f,12f,.9f,0f,0f)
        assertTrue(still.tiles.isEmpty())
    }

    @Test fun pressureRampsWithoutLiftingAndHardCutMatches064() {
        val rubber = field(false) { _,_ -> 255 }
        for (x in 12..115) {
            val p = (1f-kotlin.math.abs(64-x)/43f).coerceIn(0f,1f)
            rubber.stamp(x+.5f,32.5f,10f,p,1f,0f)
        }
        val (cut,ink) = rubber.planes()
        fun residue(x: Int): Float {
            val k = 32*width+x
            return (1-cut[k]/255f)*(1-ink[k]/255f)+ink[k]/255f
        }
        assertTrue(residue(15) in .22f.. .38f)
        assertTrue(residue(64) < .03f)
        assertTrue(residue(110) in .15f.. .38f)
        assertTrue(residue(38)>residue(50))
        assertEquals(0f,eraserForce(-.4f),0f)
        assertEquals(1f,eraserForce(1.7f),0f)
        assertEquals(.5f,eraserForce(Float.NaN),0f)
    }

    @Test fun transferUsesPressureDirectionAndFiniteTailAcrossTileBoundary() {
        fun sweep(force: Float, right: Boolean, stump: Boolean = true): IntArray {
            val rub = field(stump) { x,y -> if (x==63 && y in 27..37) 240 else 0 }
            val dir = if (right) 1f else -1f
            repeat(100) { rub.stamp(63f+(it-50)*dir,32f,13f,force,dir,0f) }
            val (cut,ink) = rub.planes()
            if (stump) assertTrue(cut.max() < 128)
            return ink
        }
        val soft = sweep(0f,true)
        val hard = sweep(1f,true)
        val reverse = sweep(1f,false)
        assertTrue(hard.sum()>soft.sum())
        assertTrue(hard.indices.any { it%width>=79 && hard[it]>0 })
        assertTrue(hard.indices.all { it%width in 64..101 || hard[it]==0 })
        assertTrue(reverse.indices.all { it%width in 25..62 || reverse[it]==0 })
        assertTrue(reverse.sum()>0)
        assertTrue(sweep(.1f,true,false).sum() in 1 until soft.sum())
        assertEquals(0,sweep(1f,true,false).sum())
    }

    @Test fun neitherApproachNorParallelMotionCreatesAHalo() {
        val rub = field(true) { x,_ -> if (x==63) 230 else 0 }
        rub.stamp(10f,32f,14f,.8f,1f,0f)
        rub.stamp(63f,32f,14f,.8f,1f,0f)
        assertFalse(rub.touched)
        val parallel = field(true) { x,_ -> if (x==63) 230 else 0 }
        parallel.stamp(63.5f,4f,14f,.8f,0f,1f)
        parallel.stamp(63.5f,60f,14f,.8f,0f,1f)
        val ink = parallel.planes().second
        assertTrue(ink.sum()>0)
        assertTrue(ink.indices.all { it%width==63 || ink[it]==0 })
    }

    @Test fun pressureModulatesOnlyExistingGraphite() {
        fun sweep(alpha: Int): Pair<IntArray,IntArray> {
            val rub = field(true) { x,_ -> if (x==20 || x==60 || x==100) alpha else 0 }
            rub.stamp(0f,32f,12f,0f,1f,0f)
            rub.stamp(128f,32f,12f,1f,1f,0f)
            return rub.planes()
        }
        val (cut,ink) = sweep(240)
        fun tail(x: Int) = (x+1..x+20).sumOf { ink[32*width+it] }
        assertTrue(tail(20)>0 && tail(20)<tail(60) && tail(60)<tail(100))
        assertTrue(cut[32*width+20] < cut[32*width+60])
        assertTrue(cut[32*width+100] in 110..124)
        assertTrue(sweep(75).second.sum()<ink.sum())
        assertEquals(0,sweep(0).second.sum())
    }

    @Test fun sameDocumentTrackAtOneAndThreeTimesZoomWithDifferentBatching() {
        fun drag(scale: Float, samples: Int): IntArray {
            val page = Viewport().apply { resize(128,64); move(64f,32f,64f,32f,scale) }
            val rub = field(true) { x,_ -> if (x==63) 225 else 0 }
            for(i in 0..samples) {
                val sx = page.x+(44f+40f*i/samples)*page.scale
                val sy = page.y+32f*page.scale
                rub.stamp((sx-page.x)/page.scale,(sy-page.y)/page.scale,13f,.72f,1f,0f)
            }
            return rub.planes().second
        }
        val a = drag(1f,2)
        assertTrue(a.sum()>0)
        assertArrayEquals(a,drag(3f,320))
    }

    @Test fun turnsFollowThePenAndNeverProjectPastTheLastContact() {
        val rub = field(true) { x,y -> if (x==63 && y==31) 255 else 0 }
        rub.stamp(55f,31.5f,12f,.8f,1f,0f)
        rub.stamp(68.5f,31.5f,12f,.8f,1f,0f)
        rub.stamp(68.5f,45f,12f,.8f,0f,1f)
        val ink = rub.planes().second
        assertTrue(ink[42*width+68]>0)
        assertTrue(ink.indices.all { ink[it]==0 || (it%width in 64..68 && it/width in 31..44) })
    }

    @Test fun gradualPressureHasNoThresholdOrStepAtTheTop() {
        val rub = field(true) { _,_ -> 255 }
        rub.stamp(0f,32.5f,15f,0f,1f,0f)
        rub.stamp(128f,32.5f,15f,1f,1f,0f)
        val row = rub.tiles.filter { it.top==32 }.sortedBy { it.left }
            .flatMap { tile -> (0 until TILE).map { tile.cells[it] ushr 24 } }
        assertEquals(width,row.size)
        assertTrue(row.first()>0 && row.last()<128)
        assertTrue(row.zipWithNext().all { (a,b) -> b-a in 0..2 })
        assertTrue(row[32]-row.first() > row.last()-row[96])
    }

    @Test fun peaksTakeMoreOfTheSameLoadAndLeaveLessForLater() {
        fun tail(tooth: Float): IntArray {
            val grid = ContactGrid(width,height,Grain { x,_ -> if (x==64) tooth else 1f }) { out,x,_,w,h ->
                for (j in 0 until h) for (i in 0 until w)
                    if (x+i==63) out[j*TILE+i] = 255 shl 24
            }
            val rub = RubField(grid,true)
            rub.stamp(56f,32.5f,12f,.85f,1f,0f)
            rub.stamp(118f,32.5f,12f,.85f,1f,0f)
            return rub.planes().second
        }
        val high = tail(1.17f)
        val low = tail(.6f)
        assertTrue(high[32*width+64]>low[32*width+64])
        fun rest(a: IntArray) = a.indices.filter { it%width>64 }.sumOf { a[it] }
        assertTrue(rest(high)<rest(low))
    }

    @Test fun repeatPassesMixHatchingWithoutDestroyingIt() {
        var image = IntArray(width*height) { if (it%4==0) 190 else 0 }
        val mass = image.sum()
        repeat(5) {
            val rub = field(true) { x,y -> image[y*width+x] }
            for (x in 10..110) rub.stamp(x.toFloat(),32f,13f,.8f,1f,0f)
            val (cut,ink) = rub.planes()
            image = IntArray(image.size) { i ->
                (image[i]*(1-cut[i]/255f)*(1-ink[i]/255f)+ink[i]).toInt()
            }
        }
        assertTrue(image[32*width+65]>0)
        assertTrue(image[32*width+64] in 15 until 190)
        assertTrue(image.sum() in (mass*.80).toInt()..(mass*1.05).toInt())
    }
}
