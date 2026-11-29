package com.stmobile

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import com.stmobile.service.GenerationServiceBridge
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class STApplication : Application(), SingletonImageLoader.Factory {

    @Inject
    lateinit var generationServiceBridge: GenerationServiceBridge

    override fun onCreate() {
        super.onCreate()
        generationServiceBridge.ensureStarted()
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components { add(OkHttpNetworkFetcherFactory()) }
            .build()
}
