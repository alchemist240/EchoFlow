package com.kshitijai.echoflow.screen

import android.app.Activity
import android.content.ContentUris
import android.content.Intent
import android.os.Bundle
import android.provider.MediaStore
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
}

/**
 * Invisible trampoline Activity handling EchoLog PWA's "Open in Gallery" Intent:
 *   intent://open-media?cid=<uuid>#Intent;scheme=echoflow;package=com.kshitijai.echoflow;end
 *
 * Security invariant: Unknown or malformed `cid` values are silently dropped so untrusted
 * websites can never probe arbitrary MediaStore photo IDs.
 */
class OpenMediaTrampolineActivity : Activity() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val uri = intent?.data
        val app = application as? EchoFlowApp
        if (uri == null || app == null) {
            finish()
            return
        }

        val scheme = uri.scheme
        val host = uri.host
        val cid = uri.getQueryParameter("cid")

        scope.launch {
            val mediaStoreId = withContext(Dispatchers.IO) {
                OpenMediaValidator.resolveAllowedMediaStoreId(
                    scheme = scheme,
                    host = host,
                    cid = cid,
                    lookupMediaStoreId = { validCid -> app.captureRepository.resolveLocalMediaId(validCid) }
                )
            }

            if (mediaStoreId != null) {
                val contentUri = ContentUris.withAppendedId(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    mediaStoreId
                )
                val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(contentUri, "image/*")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                runCatching { startActivity(viewIntent) }
            }
            finish()
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
