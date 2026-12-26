package com.surimap.feature.marker.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.surimap.core.network.sharedOkHttpClient
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request

sealed interface MarkerPhotoImage {
    data object Loading : MarkerPhotoImage

    data class Loaded(val bitmap: Bitmap) : MarkerPhotoImage

    data object Failed : MarkerPhotoImage
}

class MarkerPhotoImageLoader(private val callFactory: Call.Factory = sharedOkHttpClient) {
    suspend fun load(url: String): MarkerPhotoImage = withContext(Dispatchers.IO) {
        val httpUrl = url.toHttpUrlOrNull() ?: return@withContext MarkerPhotoImage.Failed
        try {
            callFactory.newCall(Request.Builder().url(httpUrl).build()).execute().use { response ->
                val bitmap =
                    if (response.isSuccessful) BitmapFactory.decodeStream(response.body.byteStream()) else null
                bitmap?.let(MarkerPhotoImage::Loaded) ?: MarkerPhotoImage.Failed
            }
        } catch (_: IOException) {
            MarkerPhotoImage.Failed
        }
    }
}
