package app.harbor.android.ui.ebook


/** A store's name: its owner and project when it is a file on GitHub, else its site. */
internal fun repositoryName(url: String): String {
    val parts = url.substringAfter("://").split('/')
    return if (parts[0] == "raw.githubusercontent.com" && parts.size > 2) "${parts[1]}/${parts[2]}" else parts[0]
}
