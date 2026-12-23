package app.qsmusic.soloist

internal object ConnectionSignals {
    private val ansi = Regex("""\x1B\[[0-9;]*m""")
    private val websocket = Regex("""websocket server listening on 127\.0\.0\.1:(\d+)\b""")
    private val discovery = Regex("""ZeroConf service on port (\d+) path (/\S*)""")
    private val network = Regex("""CURL error: ([67])\b""")

    fun clean(line: String) = if ('\u001b' in line) ansi.replace(line, "") else line
    private fun String.port() = toIntOrNull()?.takeIf { it in 1..65535 }
    fun socket(line: String) = websocket.find(line)?.groupValues?.get(1)?.port()
    fun endpoint(line: String): Pair<Int, String>? {
        val match = discovery.find(line) ?: return null
        val port = match.groupValues[1].port() ?: return null
        return port to match.groupValues[2]
    }
    fun networkError(line: String) = network.find(line)?.groupValues?.get(1)?.toInt()

    fun canPair(setup: Boolean, loggedIn: Boolean?, name: String?) =
        setup && loggedIn == false && !name.isNullOrBlank()
}
