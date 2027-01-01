package io.github.shnublic.grafit

internal fun gridWidth(width:Int,font:Float)=((width-20)/(150*font.coerceAtLeast(1f))).toInt().coerceIn(1,5)
