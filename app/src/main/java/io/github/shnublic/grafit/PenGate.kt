package io.github.shnublic.grafit

// Android can reassign pointer indices as a hand touches or leaves the screen.
internal class PenGate {
    var id = -1
        private set

    fun start(pointer: Int, stylus: Boolean): Boolean {
        if (!stylus || id != -1) return false
        id = pointer
        return true
    }

    fun finish(pointer: Int): Boolean {
        if (id == -1 || pointer != id) return false
        id = -1
        return true
    }

    fun reset() { id = -1 }
}

internal enum class ContactTool {
    PENCIL, ERASER, STUMP;

    companion object {
        fun select(eraserButton: Boolean, stumpSelected: Boolean) = when {
            eraserButton -> ERASER
            stumpSelected -> STUMP
            else -> PENCIL
        }
    }
}
