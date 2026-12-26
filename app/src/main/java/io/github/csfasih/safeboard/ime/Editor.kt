package io.github.csfasih.safeboard.ime

/** The part of an input connection [InputLogic] needs. Kept small so the logic can be tested on a JVM. */
interface Editor {
    fun before(count: Int): CharSequence
    fun after(count: Int): CharSequence
    fun setComposing(text: CharSequence)
    fun finishComposing()

    /** Marks existing text as composing. */
    fun composeRegion(start: Int, end: Int)
    fun commit(text: CharSequence)
    fun delete(before: Int, after: Int)
    fun select(start: Int, end: Int)
    fun sendKey(code: Int, meta: Int = 0)
    fun performAction(action: Int)
    fun capsMode(): Boolean
    fun beginBatch()
    fun endBatch()
}

/** What the engine host offers to [InputLogic]. */
interface Suggester {
    fun requestSuggestions(textBefore: String, presses: List<io.github.csfasih.safeboard.engine.Press>, word: String)
    fun requestPredictions(textBefore: String)
    fun requestGlide(textBefore: String, path: io.github.csfasih.safeboard.engine.GlidePath)

    /** Waits briefly for the result belonging to [word], so that a quick space still corrects it. */
    fun awaitSuggestions(textBefore: String, presses: List<io.github.csfasih.safeboard.engine.Press>, word: String): io.github.csfasih.safeboard.engine.Suggestions?
    fun learn(textBefore: String, word: String, weight: Float)
    fun unlearn(textBefore: String, word: String)
}
