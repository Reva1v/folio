package app.folio.exact

/** Why a document has no exact view. */
class ExactViewException(
    val reason: Reason,
    detail: String? = null,
    cause: Throwable? = null,
) : Exception(if (detail == null) reason.name else "$reason: $detail", cause) {

    enum class Reason {
        /** The file cannot be read as a document. */
        DAMAGED,

        /** The document is protected by a password. */
        PASSWORD,

        /** The conversion took longer than the limit. */
        TIMEOUT,

        /** The phone ran out of memory or storage. */
        MEMORY,

        /** The engine is not installed or cannot start. */
        UNAVAILABLE,
    }
}
