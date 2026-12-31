package io.github.shnublic.grafit

// Store a frozen edit once. A redo never samples the paper or runs pickup again.
internal class SheetHistory {
    private sealed interface Edit {
        class Pencil(val mark: Mark) : Edit
        class Rub(val pass: Erasure) : Edit
        data object Clear : Edit
    }

    private val cleared = ArrayDeque<List<Mark>>()
    private val future = ArrayDeque<Edit>()
    val marks = ArrayList<Mark>()
    var cuts = 0; private set
    val canUndo get() = marks.isNotEmpty() || cleared.isNotEmpty()
    val canRedo get() = future.isNotEmpty()

    fun replace(page: List<Mark>) {
        marks.clear()
        marks.addAll(page)
        cuts = page.sumOf { it.erasures.size }
    }

    fun append(newMarks: List<Mark>) {
        future.clear()
        marks.addAll(newMarks)
        cuts += newMarks.sumOf { it.erasures.size }
    }

    fun commit(rub: Erasure) {
        future.clear()
        attach(rub)
    }

    private fun attach(rub: Erasure) {
        val last = marks.last()
        marks[marks.lastIndex] = last.copy(erasures = last.erasures + rub)
        cuts++
    }

    fun clear() {
        future.clear()
        clearPage()
    }

    private fun clearPage() {
        cleared.addLast(marks.toList())
        replace(emptyList())
    }

    // Return the first affected mark for display-list invalidation.
    fun undo(onPaper: (Mark) -> Mark): Int {
        val index = marks.lastIndex
        val last = marks.lastOrNull()
        if (last == null) {
            replace(cleared.removeLast().map(onPaper))
            future.addLast(Edit.Clear)
            return 0
        }
        if (last.erasures.isEmpty()) future.addLast(Edit.Pencil(marks.removeAt(index)))
        else {
            future.addLast(Edit.Rub(last.erasures.last()))
            marks[index] = last.copy(erasures = last.erasures.dropLast(1))
            cuts--
        }
        return index
    }

    fun redo(onPaper: (Mark) -> Mark): Int = when (val edit = future.removeLast()) {
        is Edit.Pencil -> { marks.add(onPaper(edit.mark)); marks.lastIndex }
        is Edit.Rub -> { attach(edit.pass); marks.lastIndex }
        Edit.Clear -> { clearPage(); 0 }
    }
}
