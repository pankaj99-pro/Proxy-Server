package com.turbovpn.pro.di

import android.content.Context
import com.jakewharton.retrofit2.converter.kotlinx.serialization.asConverterFactory
import com.turbovpn.pro.BuildConfig
import com.turbovpn.pro.data.remote.VpnApiService
import com.turbovpn.pro.vpn.NativePacketEngine
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {

    @Provides
    @Singleton
    fun provideJson(): Json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
    }

    @Provides
    @Singleton
    fun provideOkHttpClient(): OkHttpClient {
        val logging = HttpLoggingInterceptor().apply {
            level = if (BuildConfig.DEBUG) HttpLoggingInterceptor.Level.BASIC else HttpLoggingInterceptor.Level.NONE
        }
        return OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .writeTimeout(8, TimeUnit.SECONDS)
            .addInterceptor(logging)
            .build()
    }

    @Provides
    @Singleton
    fun provideVpnApiService(okHttpClient: OkHttpClient, json: Json): VpnApiService {
        val contentType = "application/json".toMediaType()
        val initialBase = BuildConfig.CONTROL_PLANE_BASE_URL
            .trim()
            .takeIf { it.startsWith("https://") || it.startsWith("http://") }
            ?.let { if (it.endsWith("/")) it else "$it/" }
            ?: "https://localhost/"
        return Retrofit.Builder()
            .baseUrl(initialBase)
            .client(okHttpClient)
            .addConverterFactory(json.asConverterFactory(contentType))
            .build()
            .create(VpnApiService::class.java)
    }

    @Provides
    @Singleton
    fun provideNativePacketEngine(): NativePacketEngine = NativePacketEngine()

    @Provides
    @Singleton
    fun provideSharedPreferences(@ApplicationContext context: Context) =
        context.getSharedPreferences("turbovpn_prefs", Context.MODE_PRIVATE)
}
