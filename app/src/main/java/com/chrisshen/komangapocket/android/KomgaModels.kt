package com.chrisshen.komangapocket.android

enum class KomgaAuth { Password, ApiKey }

class KomgaCredentials(
    val address: String,
    val auth: KomgaAuth,
    val username: String,
    val secret: String,
)

data class KomgaIdentity(val id: String, val name: String)

data class KomgaLibrary(val id: String, val name: String)

data class KomgaConnection(val identity: KomgaIdentity, val libraries: List<KomgaLibrary>)

data class KomgaProgress(val page: Int, val completed: Boolean, val readDate: String? = null)

data class KomgaSeries(
    val id: String,
    val title: String,
    val author: String,
    val summary: String,
    val libraryId: String,
    val bookCount: Int,
    val readCount: Int,
    val inProgressCount: Int,
    val authors: List<String> = if (author.isBlank()) emptyList() else listOf(author),
    val tags: List<String> = emptyList(),
)

data class KomgaBook(
    val id: String,
    val seriesId: String,
    val title: String,
    val pageCount: Int,
    val progress: KomgaProgress?,
    val revision: String?,
    val isEpub: Boolean,
    val epubDivinaCompatible: Boolean = false,
) {
    val canReadImages: Boolean get() = pageCount > 0 && (!isEpub || epubDivinaCompatible)
    val isTextEpub: Boolean get() = isEpub && !epubDivinaCompatible
}

data class KomgaSeriesPage(val items: List<KomgaSeries>, val total: Int, val nextPage: Int?)
