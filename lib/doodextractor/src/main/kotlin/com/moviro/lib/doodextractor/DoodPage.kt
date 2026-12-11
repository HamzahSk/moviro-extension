package com.moviro.lib.doodextractor

internal object DoodPage {
    fun passPath(html: String): String? = Regex("""/pass_md5/[^'"\s<>]+""").find(html)?.value
}
