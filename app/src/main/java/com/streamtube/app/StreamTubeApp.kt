package com.streamtube.app

import com.streamtube.app.ui.isTelevision
import android.app.Application
import androidx.work.Configuration
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.allowRgb565
import coil3.request.crossfade
import com.streamtube.app.data.net.Http
import com.streamtube.app.data.net.NewPipeDownloader
import org.schabi.newpipe.extractor.NewPipe

class StreamTubeApp : Application(), SingletonImageLoader.Factory, Configuration.Provider {
    lateinit var container: AppContainer
        private set

    /** WorkManager starts when first asked for, not before the app itself. */
    override val workManagerConfiguration: Configuration get() = Configuration.Builder().build()

    override fun onCreate() {
        super.onCreate()
        CrashLog.install(this)
        Http.init(cacheDir)
        NewPipe.init(NewPipeDownloader())
        container = AppContainer(this)
    }

    private val small by lazy { com.streamtube.app.util.DeviceMemory.isSmall(this) }

    override fun newImageLoader(context: PlatformContext): ImageLoader = ImageLoader.Builder(context)
        .components {
            add(com.streamtube.app.ui.components.SharpPosters())
            add(OkHttpNetworkFetcherFactory(callFactory = { Http.client }))
            // Animated WebP / GIF in comments.
            if (android.os.Build.VERSION.SDK_INT >= 28) add(coil3.gif.AnimatedImageDecoder.Factory()) else add(coil3.gif.GifDecoder.Factory())
        }
        .memoryCache { MemoryCache.Builder().maxSizePercent(context, if (small) 0.12 else 0.25).build() }
        // Half the memory for a photograph, and no difference to be seen from a sofa.
        .allowRgb565(small)
        .diskCache { DiskCache.Builder().directory(cacheDir.resolve("images")).maxSizeBytes((if (small) 160L else 512L) * 1024 * 1024).build() }
        // Many pictures fading at once is what a small TV box is slow at.
        .crossfade(if (isTelevision() && small) 0 else if (isTelevision()) 90 else 180)
        .build()
}
