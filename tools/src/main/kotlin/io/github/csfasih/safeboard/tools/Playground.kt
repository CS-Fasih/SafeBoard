package io.github.csfasih.safeboard.tools

import io.github.csfasih.safeboard.engine.KeyGeometry
import io.github.csfasih.safeboard.engine.LanguagePack
import io.github.csfasih.safeboard.engine.Press
import io.github.csfasih.safeboard.engine.SuggestEngine
import io.github.csfasih.safeboard.engine.UserHistory
import java.io.File
import java.io.RandomAccessFile
import java.nio.channels.FileChannel

internal fun openPack(file: File): LanguagePack =
    RandomAccessFile(file, "r").use { LanguagePack.open(it.channel.map(FileChannel.MapMode.READ_ONLY, 0, file.length())) }

/** `tools try --pack en.sbd --text "how are"`: shows what the keyboard would suggest. */
internal class Playground(args: List<String>) {
    private val o = Options(args)

    fun run() {
        val engine = SuggestEngine(UserHistory())
        engine.setLanguages(o.all("pack").map { openPack(File(it)) })
        engine.geometry = KeyGeometry.QWERTY
        for (text in o.all("text")) {
            val cut = text.indexOfLast { it == ' ' } + 1
            val context = engine.contextOf(text.substring(0, cut))
            val word = text.substring(cut)
            if (word.isEmpty()) {
                println("$text| → " + engine.predict(context).joinToString(" · ") { "%s %.1f".format(it.text, it.score) })
            } else {
                val s = engine.suggest(context, word.map { Press(it) }, word)
                println("$text| known=${s.typedKnown} auto=${s.autocorrect?.text} rank=${s.typedRank} → " +
                    s.items.joinToString(" · ") { "%s %.1f".format(it.text, it.score) })
            }
        }
    }
}
