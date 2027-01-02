package com.RobinNotBad.BiliClient.activity.reply

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.PictureMediaStore
import com.RobinNotBad.BiliClient.activity.ImageViewerActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

internal object ReplyCardExport {
    private val rendering = AtomicBoolean()

    const val EXTRA_CARD = "reply_card_file"

    fun preview(activity: FragmentActivity, card: ReplyCard) {
        val app = activity.applicationContext
        activity.lifecycleScope.launch {
            if (!rendering.compareAndSet(false, true)) return@launch
            try {
                MsgUtil.showMsg(app.getString(R.string.reply_card_generating))
                val file = runInterruptible(Dispatchers.IO) {
                    ReplyCardFiles.stage(app.cacheDir, ReplyCardBitmap(app, card)::write)
                }
                if (!activity.isFinishing && activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                    activity.startActivity(Intent(activity, ImageViewerActivity::class.java)
                        .putExtra(EXTRA_CARD, file.name))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: ReplyCard.TooLong) {
                MsgUtil.showMsg(app.getString(R.string.reply_card_too_long))
            } catch (_: Exception) {
                MsgUtil.showMsg(app.getString(R.string.reply_card_failed))
            } catch (_: OutOfMemoryError) {
                MsgUtil.showMsg(app.getString(R.string.reply_card_failed))
            } finally {
                rendering.set(false)
            }
        }
    }

    internal fun chooser(context: Context, uri: Uri): Intent {
        require(uri.scheme == "content")
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newUri(context.contentResolver, "PNG", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(send, context.getString(R.string.reply_card_share)).apply {
            clipData = send.clipData
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
}

/** 只在评论图片查看器 onCreate 时注册。旋转或系统重建后仍从原 Intent 取图。 */
internal class ReplyCardActions(private val activity: FragmentActivity, private val file: File) {
    private var saving = false
    private val create = activity.registerForActivityResult(
        ActivityResultContracts.CreateDocument("image/png")
    ) { uri ->
        if (uri == null) saving = false
        else write {
            require(uri.scheme == "content")
            ReplyCardFiles.copyDocument(file) { activity.contentResolver.openOutputStream(uri) }
        }
    }

    fun share() {
        try {
            check(file.isFile && file.length() > 0)
            val uri = FileProvider.getUriForFile(activity, activity.packageName + ".FileProvider", file)
            activity.startActivity(ReplyCardExport.chooser(activity, uri))
        } catch (_: Exception) {
            failed()
        }
    }

    fun save() {
        if (saving) return
        saving = true
        if (ReplyCardFiles.useGallery(Build.VERSION.SDK_INT)) {
            write {
                ReplyCardFiles.publish(file) { PictureMediaStore.publishToGallery(activity.applicationContext, it) }
            }
        } else {
            try {
                create.launch(file.name)
            } catch (_: Exception) {
                saving = false
                failed()
            }
        }
    }

    private fun write(block: () -> Unit) {
        saving = true
        activity.lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) { block() }
                MsgUtil.showMsg(activity.getString(R.string.reply_card_saved))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                failed()
            } finally {
                saving = false
            }
        }
    }

    private fun failed() = MsgUtil.showMsg(activity.getString(R.string.reply_card_failed))
}
