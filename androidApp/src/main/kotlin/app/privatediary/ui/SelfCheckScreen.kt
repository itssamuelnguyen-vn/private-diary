package app.privatediary.ui

import android.os.Build
import android.system.Os
import android.system.OsConstants
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.privatediary.R
import app.privatediary.data.SqlCipherSelfCheck
import app.privatediary.shared.crypto.SodiumSelfCheck
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private sealed interface Outcome<out T> {
    data class Ok<T>(val value: T) : Outcome<T>
    data class Failed(val step: String) : Outcome<Nothing>
}

private data class Report(
    val sodium: Outcome<Unit>,
    val sqlcipher: Outcome<SqlCipherSelfCheck.Result>,
)

/**
 * TẠM THỜI cho Giai đoạn 0: hiện kết quả tự kiểm tra thư viện native trên máy thật (không có emulator).
 * Không hiển thị dữ liệu nào của người dùng. Xoá ở Giai đoạn 1.
 */
@Composable
fun SelfCheckScreen() {
    var report by remember { mutableStateOf<Report?>(null) }
    LaunchedEffect(Unit) {
        report = withContext(Dispatchers.Default) { runChecks() }
    }

    Column(
        modifier = Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(R.string.selfcheck_title), style = MaterialTheme.typography.headlineSmall)
        val pageKb = (Os.sysconf(OsConstants._SC_PAGESIZE) / BYTES_PER_KB).toInt()
        Text(stringResource(R.string.selfcheck_device, Build.VERSION.SDK_INT, pageKb))
        val r = report
        if (r == null) {
            Text(stringResource(R.string.selfcheck_running))
        } else {
            Text(
                when (val s = r.sodium) {
                    is Outcome.Ok -> stringResource(R.string.selfcheck_sodium_ok)
                    is Outcome.Failed -> stringResource(R.string.selfcheck_sodium_fail, s.step)
                },
            )
            Text(
                when (val s = r.sqlcipher) {
                    is Outcome.Ok -> stringResource(
                        R.string.selfcheck_sqlcipher,
                        s.value.cipherVersion,
                        stringResource(
                            if (s.value.hasFts5CompileOption && s.value.fts5TableWorks) {
                                R.string.selfcheck_yes
                            } else {
                                R.string.selfcheck_no
                            },
                        ),
                    )
                    is Outcome.Failed -> stringResource(R.string.selfcheck_sqlcipher_fail, s.step)
                },
            )
        }
    }
}

private fun runChecks(): Report {
    val sodium = runCatching { SodiumSelfCheck.run() }.fold(
        onSuccess = { failedStep -> if (failedStep == null) Outcome.Ok(Unit) else Outcome.Failed(failedStep) },
        onFailure = { Outcome.Failed(it.javaClass.simpleName) },
    )
    val sqlcipher = runCatching { SqlCipherSelfCheck.run() }.fold(
        onSuccess = { Outcome.Ok(it) },
        onFailure = { Outcome.Failed(it.javaClass.simpleName) },
    )
    return Report(sodium, sqlcipher)
}

private const val BYTES_PER_KB = 1024L
