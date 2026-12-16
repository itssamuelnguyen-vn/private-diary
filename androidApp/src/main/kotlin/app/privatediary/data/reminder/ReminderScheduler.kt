package app.privatediary.data.reminder

import android.content.Context
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import app.privatediary.domain.ReminderPlan
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.flow.first

/**
 * One WorkManager request at a time (SPEC 4.12): no exact alarm, so no permission for one, and the reminder may come
 * some minutes late. The request carries only its own due time.
 */
class ReminderScheduler(
    private val context: Context,
    private val now: () -> Instant = Instant::now,
) : ReminderPlan {
    private val work get() = WorkManager.getInstance(context)

    override suspend fun planned(): Instant? = work.getWorkInfosForUniqueWorkFlow(WORK_NAME).first()
        .filterNot { it.state.isFinished }
        .firstNotNullOfOrNull { info -> info.tags.firstNotNullOfOrNull(::dueTime) }

    override fun replace(at: Instant) = enqueue(at, ExistingWorkPolicy.REPLACE)

    override suspend fun planAfterThis(at: Instant) {
        val waiting = work.getWorkInfosForUniqueWorkFlow(WORK_NAME).first()
            .any { it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.BLOCKED }
        if (!waiting) enqueue(at, ExistingWorkPolicy.APPEND_OR_REPLACE)
    }

    override fun cancel() {
        work.cancelUniqueWork(WORK_NAME)
    }

    private fun enqueue(at: Instant, policy: ExistingWorkPolicy) {
        val request = OneTimeWorkRequestBuilder<ReminderWorker>()
            .setInitialDelay(maxOf(Duration.ZERO, Duration.between(now(), at)))
            .addTag(DUE_TAG + at.toEpochMilli())
            .build()
        work.enqueueUniqueWork(WORK_NAME, policy, request)
    }

    private fun dueTime(tag: String): Instant? =
        tag.takeIf { it.startsWith(DUE_TAG) }?.removePrefix(DUE_TAG)?.toLongOrNull()?.let(Instant::ofEpochMilli)

    companion object {
        const val WORK_NAME = "reminder"
        private const val DUE_TAG = "due:"
    }
}
