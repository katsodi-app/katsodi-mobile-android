package watch.katsodi.app.data.bundled

import android.content.Context

/** Reads the exported resources the build copies into assets/generated. */
object BundledAssets {
    fun load(context: Context): BundledData {
        val assets = context.assets
        fun read(name: String) = assets.open("generated/$name").bufferedReader(Charsets.UTF_8).use { it.readText() }
        return BundledData.parse(read("strings.json"), read("palettes.json"), read("fandoms.json"))
    }

    fun posterUri(file: String): String = "file:///android_asset/fandoms/$file"

    fun stickerUri(id: String): String = "file:///android_asset/stickers/$id.png"
}
