package tessera.snapshot

/** The UTF-8 text of a file, or null when there is no such file. */
internal expect fun readFile(path: String): String?

/** Writes a file, creating the directories it is in. */
internal expect fun writeFile(path: String, text: String)

/** Deletes a file if it is there. */
internal expect fun deleteFile(path: String)
