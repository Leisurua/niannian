package org.example.niannian.feature.family

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.example.niannian.data.ApiFailure
import org.example.niannian.data.FamilyRepository
import org.example.niannian.data.SecureSession
import org.example.niannian.shared.BuildConfig
import org.json.JSONObject
import java.util.UUID

private const val DELETION_CHANNEL = "account-deletion"
private const val COMPLETION_MESSAGE = "账户删除已全部核验完成。"
private const val UNCONFIRMED_REQUEST_WINDOW = 24 * 60 * 60 * 1000L

internal fun deletionIsComplete(value: JSONObject): Boolean {
    val providers = value.optJSONArray("providers") ?: return false
    return value.optString("status") == "COMPLETED" && value.optString("local_status") == "ERASED" &&
        value.optJSONObject("backup")?.optString("status") == "CONFIRMED" &&
        (0 until providers.length()).all { providers.optJSONObject(it)?.optString("status") == "CONFIRMED" }
}

internal object DeletionCompletion {
    private const val JOB_ID = 7302
    private const val NOTICE_ID = 7302
    private val storage = Mutex()
    private val syncing = Mutex()
    private val completion = MutableStateFlow(emptyList<String>())
    val completed = completion.asStateFlow()

    private fun store(context: Context) = SecureSession(context, "account-deletion-receipts")

    suspend fun watch(context: Context, server: String, token: String) = withContext(Dispatchers.IO) {
        storage.withLock {
            val store = store(context)
            val records = store.load()
            if (records.keys().asSequence().none { id ->
                val existing = records.getJSONObject(id)
                existing.optString("server") == server && existing.optString("receipt_token") == token
            }) {
                records.put(UUID.randomUUID().toString(), JSONObject().put("server", server)
                    .put("receipt_token", token).put("requested_at", System.currentTimeMillis()))
                store.save(records)
            }
            schedule(context)
        }
    }

    private fun schedule(context: Context): Boolean {
        val scheduler = context.getSystemService(JobScheduler::class.java)
        if (scheduler.getPendingJob(JOB_ID) != null) return true
        return scheduler.schedule(JobInfo.Builder(JOB_ID, ComponentName(context, DeletionCompletionJob::class.java))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPeriodic(15 * 60 * 1000L)
            .setPersisted(true).build()) == JobScheduler.RESULT_SUCCESS
    }

    suspend fun sync(context: Context, repository: FamilyRepository) = withContext(Dispatchers.IO) {
        syncing.withLock {
            val store = store(context)
            val pending = storage.withLock {
                val records = store.load()
                publish(context, records)
                records.keys().asSequence().filter { records.getJSONObject(it).has("receipt_token") }
                    .map { it to records.getJSONObject(it) }.toList()
            }
            for ((id, record) in pending) {
                val result = try {
                    repository.deletionReceipt(record.getString("server"), record.getString("receipt_token"))
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (error: ApiFailure) {
                    if (error.status == 404 && !record.optBoolean("accepted") &&
                        System.currentTimeMillis() - record.getLong("requested_at") >= UNCONFIRMED_REQUEST_WINDOW) {
                        storage.withLock {
                            val records = store.load()
                            records.remove(id)
                            store.save(records)
                        }
                    }
                    continue
                } catch (_: Exception) { continue }
                val complete = deletionIsComplete(result)
                if (complete || !record.optBoolean("accepted")) storage.withLock {
                    val records = store.load()
                    records.put(id, if (complete) JSONObject().put("complete", true) else record.put("accepted", true))
                    store.save(records)
                }
            }
            storage.withLock { publish(context, store.load()) }
        }
    }

    private fun publish(context: Context, records: JSONObject) {
        val ids = records.keys().asSequence().toList()
        val done = ids.filter { records.getJSONObject(it).optBoolean("complete") }
        completion.value = done
        if (ids.any { records.getJSONObject(it).has("receipt_token") }) schedule(context)
        else context.getSystemService(JobScheduler::class.java).cancel(JOB_ID)
        if (done.isEmpty() || done.none { !records.getJSONObject(it).optBoolean("notified") }) return

        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(DELETION_CHANNEL, "账户删除结果", NotificationManager.IMPORTANCE_DEFAULT))
        if (!manager.areNotificationsEnabled() || manager.getNotificationChannel(DELETION_CHANNEL).importance == NotificationManager.IMPORTANCE_NONE) return
        val intent = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return
        val open = PendingIntent.getActivity(context, NOTICE_ID, intent, PendingIntent.FLAG_IMMUTABLE)
        try {
            manager.notify(NOTICE_ID, Notification.Builder(context, DELETION_CHANNEL)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle("念念 · 账户删除")
                .setContentText(COMPLETION_MESSAGE)
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .setContentIntent(open).setAutoCancel(true).setOnlyAlertOnce(true).build())
        } catch (_: SecurityException) { return }
        done.forEach { records.getJSONObject(it).put("notified", true) }
        store(context).save(records)
    }

    suspend fun acknowledge(context: Context, ids: List<String>) = withContext(Dispatchers.IO) {
        storage.withLock {
            val store = store(context)
            val records = store.load()
            ids.forEach { id -> if (records.optJSONObject(id)?.optBoolean("complete") == true) records.remove(id) }
            store.save(records)
            context.getSystemService(NotificationManager::class.java).cancel(NOTICE_ID)
            publish(context, records)
        }
    }

    fun backgroundRepository(context: Context) = FamilyRepository(store(context), BuildConfig.DEBUG, accountOrigin = "")
}

class DeletionCompletionJob : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        job = scope.launch {
            try { DeletionCompletion.sync(applicationContext, DeletionCompletion.backgroundRepository(applicationContext)) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { /* The periodic job and receipt remain available for the next check. */ }
            finally { if (isActive) jobFinished(params, false) }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        job?.cancel()
        return false
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}

@Composable
internal fun DeletionCompletionNotice(repository: FamilyRepository) {
    val context = LocalContext.current.applicationContext
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    val done by DeletionCompletion.completed.collectAsState()
    LaunchedEffect(context, lifecycle, repository) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (isActive) {
                try { DeletionCompletion.sync(context, repository) }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { /* Try again on the next check. */ }
                delay(60_000)
            }
        }
    }
    if (done.isNotEmpty()) {
        val acknowledge: () -> Unit = {
            scope.launch {
                try { DeletionCompletion.acknowledge(context, done) }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { /* An unsaved acknowledgement can be retried. */ }
            }
        }
        AlertDialog(onDismissRequest = acknowledge, title = { Text("账户删除完成") },
            text = { Text("$COMPLETION_MESSAGE 可在本人数据管理中打开已保存的凭证查看详情。") },
            confirmButton = { TextButton(onClick = acknowledge) { Text("知道了") } })
    }
}
