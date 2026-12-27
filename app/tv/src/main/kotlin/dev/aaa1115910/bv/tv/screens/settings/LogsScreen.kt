package dev.aaa1115910.bv.tv.screens.settings

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ListItem
import androidx.tv.material3.Text
import dev.aaa1115910.bv.R
import dev.aaa1115910.bv.ui.theme.BVTheme
import dev.aaa1115910.bv.util.LogCatcherUtil
import dev.aaa1115910.bv.util.swapList
import dev.aaa1115910.bv.util.toast
import androidx.compose.foundation.focusable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile

@Composable
fun LogsScreen(
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val logs = remember { mutableStateListOf<File>() }
    var currentSelectFile by remember { mutableStateOf<File?>(null) }
    var saving by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf("") }

    LaunchedEffect(currentSelectFile) {
        preview = ""
        val file = currentSelectFile ?: return@LaunchedEffect
        preview = withContext(Dispatchers.IO) {
            try {
                RandomAccessFile(file, "r").use { input ->
                    val length = minOf(32_768L, input.length()).toInt()
                    input.seek(input.length() - length)
                    val bytes = ByteArray(length)
                    input.readFully(bytes)
                    bytes.toString(Charsets.UTF_8)
                }
            } catch (_: java.io.IOException) {
                ""
            }
        }
    }

    val updateLogs = {
        LogCatcherUtil.updateLogFiles()
        val newLogs = (LogCatcherUtil.manualFiles + LogCatcherUtil.crashFiles)
            .sortedByDescending { it.lastModified() }
        logs.swapList(newLogs)
    }

    LaunchedEffect(Unit) { updateLogs() }

    LogsScreenContent(
        modifier = modifier,
        preview = preview,
        clearPreview = { currentSelectFile = null },
        logs = logs,
        onFocusLogFile = { currentSelectFile = it },
        onClickCreateLog = {
            if (!saving) scope.launch {
                saving = true
                try {
                    withContext(Dispatchers.IO) { LogCatcherUtil.logLogcat(manual = true) }
                    "已保存至本机".toast(context)
                    updateLogs()
                } finally {
                    saving = false
                }
            }
        }
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun LogsScreenContent(
    modifier: Modifier = Modifier,
    preview: String,
    clearPreview: () -> Unit,
    logs: List<File>,
    onFocusLogFile: (File) -> Unit,
    onClickCreateLog: () -> Unit
) {
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            Box(
                modifier = Modifier.padding(start = 48.dp, top = 24.dp, bottom = 8.dp, end = 48.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = stringResource(id = R.string.title_activity_logs),
                        fontSize = 48.sp
                    )
                }
            }
        }
    ) { innerPadding ->
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            Box(
                modifier = Modifier.weight(1f)
            ) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        horizontal = 36.dp,
                        vertical = 12.dp
                    )
                ) {
                    item {
                        CreateLogItem(
                            modifier = Modifier.focusRequester(focusRequester),
                            onFocus = clearPreview,
                            onClick = onClickCreateLog
                        )
                    }
                    items(items = logs) { logFile ->
                        LogItem(
                            filename = logFile.name,
                            size = logFile.length(),
                            onFocus = { onFocusLogFile(logFile) }
                        )
                    }
                    if (logs.isEmpty()) {
                        item {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(200.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(text = stringResource(R.string.log_list_empty))
                            }
                        }
                    }
                }
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                if (preview.isNotBlank()) {
                    val lines = remember(preview) { preview.lines().asReversed() }
                    LazyColumn(modifier = Modifier.fillMaxSize().padding(16.dp).focusable()) {
                        items(lines) { Text(text = it, fontSize = 12.sp) }
                    }
                } else {
                    Text(
                        text = stringResource(R.string.log_preview_empty),
                    )
                }
            }
        }
    }
}

@Composable
fun LogItem(
    modifier: Modifier = Modifier,
    filename: String,
    size: Long,
    onFocus: () -> Unit
) {
    ListItem(
        modifier = modifier
            .onFocusChanged {
                if (it.hasFocus) onFocus()
            },
        selected = false,
        onClick = { /*TODO*/ },
        headlineContent = {
            Text(text = filename)
        },
        supportingContent = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = if (filename.startsWith("logs_manual"))
                        stringResource(R.string.log_type_manual)
                    else
                        stringResource(R.string.log_type_crash)
                )
                Text(
                    text = "${size / 1024} KB"
                )
            }
        }
    )
}

@Composable
fun CreateLogItem(
    modifier: Modifier = Modifier,
    onFocus: () -> Unit,
    onClick: () -> Unit,
) {
    ListItem(
        modifier = modifier
            .onFocusChanged {
                if (it.hasFocus) onFocus()
            },
        selected = false,
        onClick = onClick,
        headlineContent = {
            Text(text = stringResource(R.string.log_save_now_button))
        }
    )
}

@Preview
@Composable
fun LogItemPreview() {
    BVTheme {
        LogItem(
            filename = "logs_manual_3202-11-11_08:16:23.log",
            size = 2145,
            onFocus = {}
        )
    }
}

@Preview(device = "id:tv_1080p")
@Preview(device = "id:tv_1080p", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun LogsScreenContentPreview() {
    BVTheme {
        LogsScreenContent(
            preview = "",
            clearPreview = {},
            logs = listOf(
                File("logs_manual_3202-11-11_08:16:23.log"),
                File("logs_crash_3202-11-11_08:16:23.log")
            ),
            onFocusLogFile = {},
            onClickCreateLog = {}
        )
    }
}