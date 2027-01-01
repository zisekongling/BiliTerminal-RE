package com.RobinNotBad.BiliClient.activity.reply

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.PictureMediaStore
import com.RobinNotBad.BiliClient.util.TerminalDialog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

internal object ReplyCardExport {
    private val rendering = AtomicBoolean()

    fun choose(activity: FragmentActivity, card: ReplyCard) {
        TerminalDialog.menu(activity, items = listOf(
            activity.getString(R.string.reply_card_share), activity.getString(R.string.reply_card_save)
        )) { export(activity, card, save = it == 1) }.show()
    }

    private fun export(activity: FragmentActivity, card: ReplyCard, save: Boolean) {
        val app = activity.applicationContext
        activity.lifecycleScope.launch {
            if (!rendering.compareAndSet(false, true)) return@launch
            try {
                MsgUtil.showMsg(app.getString(R.string.reply_card_generating))
                val destination = ReplyCardFiles.destination(save, Build.VERSION.SDK_INT)
                val file = withContext(Dispatchers.IO) {
                    ReplyCardFiles.stage(app.cacheDir, destination, ReplyCardBitmap(app, card)::write) {
                        PictureMediaStore.publishToGallery(app, it)
                    }
                }
                if (destination == ReplyCardFiles.Destination.GALLERY) {
                    MsgUtil.showMsg(app.getString(R.string.reply_card_saved))
                } else if (!activity.isFinishing && activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                    if (save) {
                        val picker = ReplyCardSaveFragment().apply {
                            arguments = Bundle().apply { putString("file", file.name) }
                        }
                        activity.supportFragmentManager.beginTransaction().add(picker, null).commitNow()
                    } else {
                        val uri = FileProvider.getUriForFile(app, app.packageName + ".FileProvider", file)
                        activity.startActivity(chooser(activity, uri))
                    }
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

/** Android 4.4–9 由系统选择保存位置，不申请整个存储卷的读写权限。 */
class ReplyCardSaveFragment : Fragment() {
    private val create = registerForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri ->
        finishSave(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            try {
                create.launch(requireNotNull(requireArguments().getString("file")))
            } catch (_: Exception) {
                MsgUtil.showMsg(getString(R.string.reply_card_failed))
                finishSave(null)
            }
        }
    }

    private fun finishSave(uri: Uri?) {
        val app = requireContext().applicationContext
        val name = requireNotNull(requireArguments().getString("file"))
        val file = File(File(app.cacheDir, ReplyCardFiles.DIRECTORY), File(name).name)
        lifecycleScope.launch {
            try {
                if (uri != null) {
                    withContext(Dispatchers.IO) {
                        require(uri.scheme == "content")
                        checkNotNull(app.contentResolver.openOutputStream(uri)).use { output ->
                            file.inputStream().use { it.copyTo(output) }
                        }
                    }
                    MsgUtil.showMsg(app.getString(R.string.reply_card_saved))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                MsgUtil.showMsg(app.getString(R.string.reply_card_failed))
            } finally {
                file.delete()
                if (isAdded) parentFragmentManager.beginTransaction().remove(this@ReplyCardSaveFragment).commitAllowingStateLoss()
            }
        }
    }
}
