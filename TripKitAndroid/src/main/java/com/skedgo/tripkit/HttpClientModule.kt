package com.skedgo.tripkit

import android.content.Context
import android.content.SharedPreferences
import com.google.gson.Gson
import com.haroldadmin.cnradapter.NetworkResponseAdapterFactory
import com.instabug.library.okhttplogger.InstabugOkhttpInterceptor
import com.skedgo.tripkit.a2brouting.A2bRoutingDataModule
import com.skedgo.tripkit.a2brouting.FailoverA2bRoutingApi
import com.skedgo.tripkit.configuration.AppVersionNameRepository
import com.skedgo.tripkit.configuration.GetAppVersion
import com.skedgo.tripkit.configuration.ServerManager
import com.skedgo.tripkit.data.regions.RegionService
import com.skedgo.tripkit.regionrouting.RegionRoutingApi
import com.skedgo.tripkit.regionrouting.RegionRoutingAutoCompleter
import com.skedgo.tripkit.regionrouting.RegionRoutingRepository
import dagger.Lazy
import dagger.Module
import dagger.Provides
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.adapter.rxjava2.RxJava2CallAdapterFactory
import retrofit2.converter.gson.GsonConverterFactory
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.inject.Named
import javax.inject.Singleton

/**
 * @suppress
 */
@Module
open class HttpClientModule(
    private val buildFlavor: String?,
    private val version: String?,
    private val configs: Configs,
    private val appDeactivatedListener: (() -> Unit)? = null,
    private val errorInterceptor: ErrorHandlingInterceptor? = null,
    private val useInstabugNetworkInterceptor: Boolean = false
) {

    @Singleton
    @Provides
    open fun httpClient(addCustomHeaders: AddCustomHeaders): OkHttpClient {
        val builder = httpClientBuilder()
            .addInterceptor(addCustomHeaders)

        if (configs.baseUrlAdapterFactory() != null) {
            try {
                builder.addInterceptor(BaseUrlOverridingInterceptor(configs.baseUrlAdapterFactory()!!))
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
        builder.addInterceptor(
            errorInterceptor ?: ErrorHandlingInterceptor(appDeactivatedListener)
        )

        // Instabug and HttpLoggingInterceptor must be added after all business-logic
        // interceptors so they observe the final response. Instabug is added first so
        // that the logging interceptor — which buffers the response body — runs last in
        // the response path and never encounters a source that was already consumed.
        if (BuildConfig.DEBUG || useInstabugNetworkInterceptor) {
            builder.addInterceptor(InstabugOkhttpInterceptor())
        }
        if (configs.debuggable()) {
            val loggingInterceptor = HttpLoggingInterceptor()
            loggingInterceptor.level = HttpLoggingInterceptor.Level.BODY
            builder.addInterceptor(loggingInterceptor)
        }

        builder.connectTimeout(60, TimeUnit.SECONDS)
        builder.readTimeout(60, TimeUnit.SECONDS)
        builder.writeTimeout(60, TimeUnit.SECONDS)
        return builder.build()
    }

    @Provides
    open fun httpClientBuilder(): OkHttpClient.Builder {
        val dispatcher = Dispatcher().apply { maxRequestsPerHost = 15 }
        val builder = OkHttpClient.Builder().dispatcher(dispatcher)
        if (buildFlavor != null && version != null) {
            builder.addInterceptor(AddCustomUserAgent(buildFlavor, version))
        }
        return builder
    }


    @Provides
    open fun appVersionNameRepository(context: Context): AppVersionNameRepository {
        return AppVersionNameRepositoryImpl(context)
    }

    /**
     * @return A [SharedPreferences] that contains
     * internal persistent configs (e.g. UUID) for TripKit.
     */
    @Provides
    @Named("TripKitPrefs")
    open fun preferences(context: Context): SharedPreferences {
        return context.getSharedPreferences(
            TripKitConstants.PREF_NAME_TRIP_KIT,
            Context.MODE_PRIVATE
        )
    }

    @Provides
    internal fun addCustomHeaders(
        getAppVersion: GetAppVersion,
        uuidProviderLazy: Lazy<com.skedgo.tripkit.UuidProvider>,
        @Named("TripKitPrefs") sharedPreferences: SharedPreferences
    ): AddCustomHeaders {
        return AddCustomHeaders(
            getAppVersion,
            { Locale.getDefault() },
            uuidProviderLazy.get(),
            configs.userTokenProvider(),
            { configs.key().call() },
            sharedPreferences
        )
    }

    @Provides
    open fun retrofitBuilder(gson: Gson): Retrofit.Builder {
        return Retrofit.Builder()
            .baseUrl(ServerManager.configuration.apiTripGoUrl)
            .addCallAdapterFactory(NetworkResponseAdapterFactory())
            .addCallAdapterFactory(RxJava2CallAdapterFactory.create())
            .addConverterFactory(GsonConverterFactory.create(gson))
    }

    @Provides
    open fun getTripUpdateApi(builder: Retrofit.Builder, httpClient: OkHttpClient): TripUpdateApi {
        return builder
            .client(httpClient)
            .build()
            .create(TripUpdateApi::class.java)
    }

    @Singleton
    @Provides
    open fun getTripUpdater(
        context: Context, api: TripUpdateApi, gson: Gson, httpClient: OkHttpClient
    ): TripUpdater {
        val routingApi = FailoverA2bRoutingApi(
            context.resources, gson, A2bRoutingDataModule().a2bRoutingApi(gson, httpClient)
        )
        return TripUpdaterImpl(context.resources, api, gson, routingApi)
    }

    @Provides
    open fun getRegionRoutingApi(
        builder: Retrofit.Builder,
        httpClient: OkHttpClient
    ): RegionRoutingApi {
        return builder
            .client(httpClient)
            .build()
            .create(RegionRoutingApi::class.java)
    }

    @Singleton
    @Provides
    open fun getRegionRoutingService(
        api: RegionRoutingApi,
        regionService: RegionService
    ): RegionRoutingRepository {
        return RegionRoutingRepository.RegionRoutingRepositoryImpl(api, regionService)
    }

    @Singleton
    @Provides
    open fun getRegionRoutingAutoCompleter(
        api: RegionRoutingApi,
        regionService: RegionService
    ): RegionRoutingAutoCompleter {
        return RegionRoutingAutoCompleter.RegionRoutingAutoCompleterImpl(api, regionService)
    }
}
