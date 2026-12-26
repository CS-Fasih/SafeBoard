package io.github.csfasih.safeboard.tools

fun main(args: Array<String>) {
    when (args.firstOrNull()) {
        "build" -> DictionaryBuilder(BuildOptions.parse(args.drop(1))).run()
        "eval" -> Evaluation(args.drop(1)).run()
        "try" -> Playground(args.drop(1)).run()
        else -> {
            println("Usage: tools build|eval|try ... (see docs/LANGUAGE_DATA.md)")
        }
    }
}

/** Parses `--name value` pairs; repeated names accumulate. */
internal class Options(args: List<String>) {
    private val values = HashMap<String, MutableList<String>>()

    init {
        var i = 0
        while (i < args.size) {
            require(args[i].startsWith("--")) { "unexpected argument ${args[i]}" }
            values.getOrPut(args[i].drop(2)) { ArrayList() }.add(args[i + 1])
            i += 2
        }
    }

    fun all(name: String): List<String> = values[name].orEmpty()
    fun opt(name: String): String? = values[name]?.last()
    fun str(name: String): String = requireNotNull(opt(name)) { "--$name is required" }
    fun int(name: String, default: Int) = opt(name)?.toInt() ?: default
    fun float(name: String, default: Float) = opt(name)?.toFloat() ?: default
}
