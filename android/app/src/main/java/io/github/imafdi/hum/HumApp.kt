package io.github.imafdi.hum

import android.app.Application
import android.content.Context
import androidx.compose.runtime.staticCompositionLocalOf
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit

class HumApp : Application(), SingletonImageLoader.Factory {
    val hum by lazy { Hum(this, filesDir, PreferenceStore(getSharedPreferences("hum", Context.MODE_PRIVATE))) }

    override fun newImageLoader(context: Context) = ImageLoader.Builder(context)
        .components { add(OkHttpNetworkFetcherFactory(callFactory = { hum.client })) }.crossfade(200).build()
}

/** Everything the app is made of, wired together once. */
class Hum(context: Context, folder: File, val store: Store) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val client: OkHttpClient = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build()
    val gate = Gate(store)
    val api = YouTubeApi(client, gate)
    val catalog = Catalog(api, store)
    val library = Library(File(folder, "library.json"))
    val recommender = Recommender(library, api, File(folder, "suggestions.json"), scope)
    val lyrics = LyricsStore(client)
    val matcher = Matcher(api)
    val player = Player(context, library, AudioStream(client, gate), matcher, gate, store, scope, recommender::continuation)

    val search = SearchSession(api, catalog, scope)
    val updates = Updates(context, client, store, scope) { player.isPlaying || player.pausedAt > System.currentTimeMillis() - 30 * 60_000 }

    init { Diary.store = store }
}

val LocalHum = staticCompositionLocalOf<Hum> { error("No Hum") }
