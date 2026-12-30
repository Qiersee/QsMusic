package app.qsmusic.navigation

/**
 * Compose can deliver a second tap to the outgoing screen before the new one draws.
 * Compare the live stack entry and the complete requested path, including arguments.
 * A pop changes the entry immediately. No timer, persisted route or ViewModel reference.
 */
internal class PagePushGate {
    private var topId: String? = null
    private var topPath: String? = null

    fun duplicate(currentId: String?, path: String): Boolean =
        currentId != null && currentId == topId && path == topPath

    fun committed(entryId: String, path: String) {
        topId = entryId
        topPath = path
    }
}
