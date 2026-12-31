package com.kshitijai.echoflow.screen

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ContentUris
import android.content.Intent
import android.os.Bundle
import android.provider.MediaStore
import android.util.Log
import android.view.WindowManager
import com.kshitijai.echoflow.EchoFlowApp
import com.kshitijai.echoflow.data.api.CaptureValidators
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Pure validator for EchoLog's Android Gallery Deep-Link Bridge:
 *   echoflow://open-media?cid=<localCaptureUuid>
 * Only resolves mediaStoreIds explicitly recorded in EchoFlow's private local_media_map Room DB.
 */
object OpenMediaValidator {
    suspend fun resolveAllowedMediaStoreId(
        scheme: String?,
        host: String?,
        cid: String?,
        lookupMediaStoreId: suspend (String) -> Long?
    ): Long? {
        if (scheme != "echoflow" || host != "open-media") return null
        if (!CaptureValidators.isValidLocalCaptureUuid(cid)) return null
        val id = lookupMediaStoreId(cid!!) ?: return null
        return if (id > 0L) id else null
    }

    fun buildGalleryViewIntent(mediaStoreId: Long): Intent {
        val contentUri = ContentUris.withAppendedId(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            mediaStoreId
        )
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(contentUri, "image/*")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }
}

/**
 * Translucent zero-flash trampoline Activity handling EchoLog PWA's "Open in Gallery" Intent:
 *   intent://open-media?cid=<uuid>#Intent;scheme=echoflow;action=android.intent.action.VIEW;category=android.intent.category.BROWSABLE;package=com.kshitijai.echoflow;end
 *
 * Uses Theme.EchoFlow.Trampoline (Theme.Translucent.NoTitleBar) rather than Theme.NoDisplay so
 * async Room DB resolution never triggers Android's IllegalStateException on onResume().
 *
 * Security invariant: Unknown or malformed `cid` values are silently dropped so untrusted
 * websites can never probe arbitrary MediaStore photo IDs.
 */
class OpenMediaTrampolineActivity : Activity() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.setFlags(
            WindowManager.LayoutParams.FLAG_SECURE,
            WindowManager.LayoutParams.FLAG_SECURE
        )

        val uri = intent?.data
        val app = application as? EchoFlowApp
        if (uri == null || app == null) {
            Log.w(TAG, "Dropped open-media intent: missing URI or Application context")
            finish()
            return
        }

        val scheme = uri.scheme
        val host = uri.host
        val cid = uri.getQueryParameter("cid")

        scope.launch {
            try {
                val mediaStoreId = withContext(Dispatchers.IO) {
                    OpenMediaValidator.resolveAllowedMediaStoreId(
                        scheme = scheme,
                        host = host,
                        cid = cid,
                        lookupMediaStoreId = { validCid -> app.captureRepository.resolveLocalMediaId(validCid) }
                    )
                }

                if (mediaStoreId != null) {
                    launchGallerySafely(mediaStoreId)
                } else {
                    Log.w(TAG, "Silently dropped unrecognized or invalid open-media cid")
                }
            } catch (t: Throwable) {
                Log.e(TAG, "Failed resolving open-media deep link", t)
            } finally {
                finish()
            }
        }
    }

    private fun launchGallerySafely(mediaStoreId: Long) {
        val viewIntent = OpenMediaValidator.buildGalleryViewIntent(mediaStoreId)
        try {
            startActivity(viewIntent)
            Log.i(TAG, "Launched Gallery viewer for validated MediaStore ID=$mediaStoreId")
        } catch (e: ActivityNotFoundException) {
            Log.e(TAG, "Direct ACTION_VIEW failed (ActivityNotFoundException); falling back to chooser", e)
            launchChooserFallback(viewIntent)
        } catch (t: Throwable) {
            Log.e(TAG, "Direct ACTION_VIEW failed (${t.javaClass.simpleName}); falling back to chooser", t)
            launchChooserFallback(viewIntent)
        }
    }

    private fun launchChooserFallback(viewIntent: Intent) {
        try {
            val chooser = Intent.createChooser(viewIntent, "Open screenshot").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(chooser)
        } catch (t: Throwable) {
            Log.e(TAG, "Gallery chooser fallback also failed", t)
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "EchoFlowOpenMedia"
    }
}
