package com.surimap.feature.marker

import android.graphics.Bitmap
import com.surimap.feature.marker.data.MarkerPhotoImage
import com.surimap.feature.marker.data.MarkerPhotoImageLoader
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlin.reflect.KClass
import kotlinx.coroutines.runBlocking
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Timeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MarkerPhotoImageLoaderTest {
    @Test
    fun loadsPhoto() = runBlocking {
        val image = loader { 200 to png() }.load(PHOTO_URL)

        assertTrue(image is MarkerPhotoImage.Loaded)
        assertEquals(3, (image as MarkerPhotoImage.Loaded).bitmap.width)
    }

    @Test
    fun missingBrokenOrUnreachablePhotoFails() = runBlocking {
        assertEquals(MarkerPhotoImage.Failed, loader { 404 to png() }.load(PHOTO_URL))
        assertEquals(MarkerPhotoImage.Failed, loader { 200 to ByteArray(0) }.load(PHOTO_URL))
        assertEquals(MarkerPhotoImage.Failed, loader { throw IOException("offline") }.load(PHOTO_URL))
        assertEquals(MarkerPhotoImage.Failed, loader { 200 to png() }.load("not-a-url"))
    }

    private fun loader(respond: () -> Pair<Int, ByteArray>) =
        MarkerPhotoImageLoader(Call.Factory { request -> BytesCall(request, respond) })

    private fun png(): ByteArray = ByteArrayOutputStream().also { output ->
        Bitmap.createBitmap(3, 2, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, output)
    }.toByteArray()

    private class BytesCall(private val request: Request, private val respond: () -> Pair<Int, ByteArray>) : Call {
        override fun request(): Request = request

        override fun execute(): Response {
            val (code, body) = respond()
            return Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(code)
                .message("test")
                .body(body.toResponseBody())
                .build()
        }

        override fun enqueue(responseCallback: Callback) = error("async calls are not used")
        override fun cancel() = Unit
        override fun isExecuted(): Boolean = false
        override fun isCanceled(): Boolean = false
        override fun timeout(): Timeout = Timeout.NONE
        override fun <T : Any> tag(type: KClass<T>): T? = null
        override fun <T> tag(type: Class<out T>): T? = null
        override fun <T : Any> tag(type: KClass<T>, computeIfAbsent: () -> T): T = computeIfAbsent()
        override fun <T : Any> tag(type: Class<T>, computeIfAbsent: () -> T): T = computeIfAbsent()
        override fun clone(): Call = BytesCall(request, respond)
    }

    private companion object {
        const val PHOTO_URL = "https://object-storage.local/bucket/photo-1"
    }
}
