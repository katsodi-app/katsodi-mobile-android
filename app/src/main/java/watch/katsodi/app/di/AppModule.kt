package watch.katsodi.app.di

import android.content.Context
import android.os.Build
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okhttp3.OkHttpClient
import watch.katsodi.app.BuildConfig
import watch.katsodi.app.data.api.ApiClient
import watch.katsodi.app.data.api.ApiOrigin
import watch.katsodi.app.data.auth.KeystoreTokenStore
import watch.katsodi.app.data.auth.Session
import watch.katsodi.app.data.bundled.BundledAssets
import watch.katsodi.app.data.bundled.BundledData
import watch.katsodi.app.data.library.Library
import watch.katsodi.app.data.media.PrivateImages
import watch.katsodi.app.data.people.PeopleRepository
import watch.katsodi.app.data.prefs.Preferences
import watch.katsodi.app.data.rooms.RoomsRepository
import watch.katsodi.app.domain.ServerClock
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides
    @Singleton
    fun appScope(): CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    @Provides
    @Singleton
    fun bundled(@ApplicationContext context: Context): BundledData = BundledAssets.load(context)

    @Provides
    @Singleton
    fun http(): OkHttpClient = ApiClient.httpClient()

    @Provides
    @Singleton
    fun clock(): ServerClock = ServerClock()

    @Provides
    @Singleton
    fun api(http: OkHttpClient, clock: ServerClock): ApiClient = ApiClient(
        origin = ApiOrigin.resolve(BuildConfig.KATSODI_API_ORIGIN, BuildConfig.DEVELOPMENT_ORIGIN),
        http = http,
        // No device identifiers: the app version and the SDK level only.
        userAgent = "Katsodi-Android/${BuildConfig.VERSION_NAME} (${Build.VERSION.SDK_INT})",
        clock = clock,
    )

    @Provides
    @Singleton
    fun session(
        @ApplicationContext context: Context,
        api: ApiClient,
        http: OkHttpClient,
        scope: CoroutineScope,
    ): Session = Session(
        api = api,
        http = http,
        store = KeystoreTokenStore(context),
        scope = scope,
        appVersion = BuildConfig.VERSION_NAME,
        development = BuildConfig.DEVELOPMENT_ORIGIN,
    )

    @Provides
    @Singleton
    fun library(@ApplicationContext context: Context): Library = Library.open(context)

    @Provides
    @Singleton
    fun preferences(@ApplicationContext context: Context, scope: CoroutineScope): Preferences = Preferences(context, scope)

    @Provides
    @Singleton
    fun rooms(api: ApiClient): RoomsRepository = RoomsRepository(api)

    @Provides
    @Singleton
    fun people(api: ApiClient): PeopleRepository = PeopleRepository(api)

    @Provides
    @Singleton
    fun privateImages(api: ApiClient): PrivateImages = PrivateImages(api)

    @Provides
    @Singleton
    fun voice(@ApplicationContext context: Context, api: ApiClient, scope: CoroutineScope): watch.katsodi.app.media.VoiceManager =
        watch.katsodi.app.media.VoiceManager(context, api, scope)

    @Provides
    @Singleton
    fun demoViewer(@ApplicationContext context: Context, api: ApiClient, scope: CoroutineScope): watch.katsodi.app.media.DemoViewer =
        watch.katsodi.app.media.DemoViewer(context, api, scope)

    @Provides
    @Singleton
    fun demoPresenter(
        @ApplicationContext context: Context,
        api: ApiClient,
        scope: CoroutineScope,
        preferences: Preferences,
        bundled: BundledData,
    ): watch.katsodi.app.media.DemoPresenter = watch.katsodi.app.media.DemoPresenter(context, api, scope, preferences, bundled)

    @Provides
    @Singleton
    fun roomSessions(
        api: ApiClient,
        preferences: Preferences,
        host: watch.katsodi.app.media.PlayerHost,
        voice: watch.katsodi.app.media.VoiceManager,
    ): watch.katsodi.app.ui.room.RoomSessions = watch.katsodi.app.ui.room.RoomSessions(api, preferences, host, voice)

    @Provides
    @Singleton
    fun tune(host: watch.katsodi.app.media.PlayerHost, scope: CoroutineScope): watch.katsodi.app.media.TunePlayer =
        watch.katsodi.app.media.TunePlayer(host, scope)

    @Provides
    @Singleton
    fun playerHost(@ApplicationContext context: Context): watch.katsodi.app.media.PlayerHost =
        watch.katsodi.app.media.PlayerHost(
            context,
            ApiOrigin.resolve(BuildConfig.KATSODI_API_ORIGIN, BuildConfig.DEVELOPMENT_ORIGIN).toString(),
        )
}
