package tessera.terminal

/** The terminal the process runs in (stdin/stdout). Fails if stdin or stdout is not a terminal. */
public expect fun systemTerminal(): Terminal

/** Reads an environment variable. */
public expect fun getEnv(name: String): String?

/** Writes [text] to a file as UTF-8, replacing it. Used for snapshots. */
public expect fun writeTextFile(path: String, text: String)
