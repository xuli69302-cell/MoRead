package com.mozhi.reader.feature.review

import android.app.Application
import android.content.Context
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.imageDecoderEnabled

/** Windows native visual tests use BitmapFactory instead of ImageDecoder. */
class ReviewVisualApplication : Application(), SingletonImageLoader.Factory {
    override fun newImageLoader(context: Context): ImageLoader =
        ImageLoader.Builder(context).imageDecoderEnabled(false).build()
}
