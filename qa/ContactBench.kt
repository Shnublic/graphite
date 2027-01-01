package io.github.shnublic.grafit
import kotlin.system.measureNanoTime
import kotlin.math.*

fun main() {
    var checksum=0L
    for(blend in listOf(false,true)) {
        val samples=mutableListOf<Long>()
        repeat(75) { run->
            val source=ContactGrid(800,1600,null) { data,_,_,_,_->data.fill(0x9a000000.toInt()) }
            val field=RubField(source,blend)
            val t=measureNanoTime {
                for(i in 0..319) field.stamp(50f+i*2,600f+80*sin(i*.02f),12f,.5f+.4f*sin(i*.08f),1f,0f)
            }
            checksum+=field.tiles.sumOf { it.cells.sum().toLong() }
            if(run>=15) samples.add(t)
        }
        println("blend=$blend median_ns="+samples.sorted()[30]+" checksum="+checksum)
    }
}
