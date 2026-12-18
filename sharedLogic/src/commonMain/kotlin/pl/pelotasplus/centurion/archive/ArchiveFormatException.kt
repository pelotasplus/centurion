package pl.pelotasplus.centurion.archive

/** Thrown when original-file input is malformed; never silently truncated. */
class ArchiveFormatException(message: String) : Exception(message)
