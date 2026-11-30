package com.risquanter.register.telemetry

/** Text that names entries a caller chose, with a length bounded whatever the
  * entries hold: a log line or a span attribute. */
object DiagnosticText:

  /** How much of one entry is kept.
    *
    * A refusal of query or targeting text repeats the caller's words and
    * literals, and one word may run to the text's whole 2 048 characters. One
    * line per failed request is written synchronously to standard output, so a
    * long sentence makes a request's log cost follow its text. 300 characters
    * is chosen here as enough to identify where a text was refused while
    * keeping the text a fixed cost. Every entry is cut, so no kind of entry has
    * to be named here for the text to stay bounded.
    */
  private val EntryCharacterLimit: Int = 300

  /** How many entries are named. A refusal of a whole tree can hold thousands
    * of entries, and a curve request can name 10 000 nodes. 20 is chosen here
    * so the text stays a fixed cost.
    *
    * A refusal still sends every entry to the caller, because it answers the
    * caller's own request. Only the diagnostic text is cut.
    */
  private val EntryLimit: Int = 20

  /** `prefix`, then at most `EntryLimit` entries, each cut to
    * `EntryCharacterLimit` characters, then the count of the entries left out.
    * Its length is therefore bounded whatever the entries hold.
    *
    * {{{
    * bounded("Rejected: ", 25 entries)
    * // "Rejected: e1; e2; …; e20 and 5 more"
    * }}}
    */
  private[register] def bounded(prefix: String, entries: Seq[String]): String =
    val (kept, left) = entries.splitAt(EntryLimit)
    val omitted      = if left.isEmpty then "" else s" and ${left.size} more"
    kept.map(boundedEntry).mkString(prefix, "; ", omitted)

  /** One entry cut to `EntryCharacterLimit` characters, marked when cut. */
  private def boundedEntry(entry: String): String =
    if entry.length <= EntryCharacterLimit then entry
    else s"${entry.take(EntryCharacterLimit)}… (message truncated)"
