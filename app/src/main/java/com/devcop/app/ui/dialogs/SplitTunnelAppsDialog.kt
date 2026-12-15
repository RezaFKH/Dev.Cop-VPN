package com.devcop.app.ui.dialogs

import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CallSplit
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.graphics.drawable.toBitmap
import com.devcop.app.data.InstalledAppInfo
import com.devcop.app.data.InstalledAppsProvider
import com.devcop.app.masque.SplitTunnelConfig
import com.devcop.app.ui.theme.AppStrings
import com.devcop.app.ui.theme.formatLocalized
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private enum class SplitAppFilter {
    ALL,
    SELECTED,
    USER
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SplitTunnelAppsDialog(
    initialSelectedPackages: Set<String>,
    splitMode: String,
    strings: AppStrings,
    language: String = "English",
    onDismiss: () -> Unit,
    onSave: (Set<String>) -> Unit
) {
    val context = LocalContext.current
    var draftSelected by remember(initialSelectedPackages) { mutableStateOf(initialSelectedPackages) }
    var searchQuery by remember { mutableStateOf("") }
    var activeFilter by remember { mutableStateOf(SplitAppFilter.ALL) }

    val iconCache = remember { LruCache<String, ImageBitmap>(128) }
    val appsState by produceState<List<InstalledAppInfo>?>(
        initialValue = null,
        context,
        initialSelectedPackages
    ) {
        val loaded = InstalledAppsProvider.loadLaunchableApps(context)
        val present = loaded.mapTo(HashSet(loaded.size)) { it.packageName }
        val missing = initialSelectedPackages.filter { it !in present }
        if (missing.isEmpty()) {
            value = loaded
        } else {
            val extras = withContext(Dispatchers.IO) {
                val pm = context.packageManager
                missing.map { pkg ->
                    val appInfo = runCatching {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            pm.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0L))
                        } else {
                            @Suppress("DEPRECATION")
                            pm.getApplicationInfo(pkg, 0)
                        }
                    }.getOrNull()
                    if (appInfo != null) {
                        val label = runCatching { pm.getApplicationLabel(appInfo).toString().trim() }
                            .getOrNull()
                            .takeIf { !it.isNullOrBlank() }
                            ?: pkg
                        val isSys = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0 &&
                            (appInfo.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0
                        InstalledAppInfo(packageName = pkg, label = label, isSystemApp = isSys)
                    } else {
                        InstalledAppInfo(packageName = pkg, label = pkg, isSystemApp = false)
                    }
                }
            }
            value = (loaded + extras).sortedWith(
                compareBy<InstalledAppInfo> { it.label.lowercase() }.thenBy { it.packageName }
            )
        }
    }

    val filteredApps = remember(appsState, searchQuery, activeFilter, draftSelected) {
        val list = appsState.orEmpty()
        val query = searchQuery.trim().lowercase()
        list.filter { app ->
            val matchesFilter = when (activeFilter) {
                SplitAppFilter.ALL -> true
                SplitAppFilter.SELECTED -> app.packageName in draftSelected
                SplitAppFilter.USER -> !app.isSystemApp
            }
            val matchesQuery = query.isEmpty() ||
                app.label.lowercase().contains(query) ||
                app.packageName.lowercase().contains(query)
            matchesFilter && matchesQuery
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .widthIn(max = 560.dp)
                .fillMaxHeight(0.86f)
                .heightIn(max = 720.dp),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(20.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.tertiaryContainer,
                            modifier = Modifier.size(40.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.CallSplit,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onTertiaryContainer,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = strings.splitTunnelPickerTitle,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val modeLabel = if (SplitTunnelConfig.normalizeMode(splitMode) == SplitTunnelConfig.MODE_ONLY) {
                                strings.splitTunnelOnlyLabel
                            } else {
                                strings.splitTunnelBypassLabel
                            }
                            Text(
                                text = "$modeLabel • ${formatLocalized(language, strings.splitTunnelSelectedCountFormat, draftSelected.size)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("btn_split_apps_close")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close"
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Search bar
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text(strings.splitTunnelSearchHint) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = null
                        )
                    },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(
                                    imageVector = Icons.Default.Clear,
                                    contentDescription = "Clear search"
                                )
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("input_split_app_search")
                )

                Spacer(modifier = Modifier.height(10.dp))

                // Filter chips
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = activeFilter == SplitAppFilter.ALL,
                        onClick = { activeFilter = SplitAppFilter.ALL },
                        label = { Text(strings.splitTunnelFilterAll) }
                    )
                    FilterChip(
                        selected = activeFilter == SplitAppFilter.SELECTED,
                        onClick = { activeFilter = SplitAppFilter.SELECTED },
                        label = { Text("${strings.splitTunnelFilterSelected} (${draftSelected.size})") }
                    )
                    FilterChip(
                        selected = activeFilter == SplitAppFilter.USER,
                        onClick = { activeFilter = SplitAppFilter.USER },
                        label = { Text(strings.splitTunnelFilterUser) }
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

                // App list
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    val loaded = appsState
                    when {
                        loaded == null -> {
                            CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                        }
                        filteredApps.isEmpty() -> {
                            Column(
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Android,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                    modifier = Modifier.size(36.dp)
                                )
                                Text(
                                    text = strings.splitTunnelNoAppsFound,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        else -> {
                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                items(
                                    items = filteredApps,
                                    key = { it.packageName }
                                ) { app ->
                                    val isChecked = app.packageName in draftSelected
                                    SplitAppRow(
                                        app = app,
                                        checked = isChecked,
                                        iconCache = iconCache,
                                        onToggle = {
                                            draftSelected = if (isChecked) {
                                                draftSelected - app.packageName
                                            } else {
                                                draftSelected + app.packageName
                                            }
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                Spacer(modifier = Modifier.height(12.dp))

                // Bottom Actions
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = { draftSelected = emptySet() },
                        enabled = draftSelected.isNotEmpty(),
                        modifier = Modifier.testTag("btn_split_apps_clear_dialog")
                    ) {
                        Text(strings.splitTunnelClearAll)
                    }

                    Button(
                        onClick = { onSave(draftSelected) },
                        modifier = Modifier.testTag("btn_split_apps_done")
                    ) {
                        Text(strings.splitTunnelDone)
                    }
                }
            }
        }
    }
}

@Composable
private fun SplitAppRow(
    app: InstalledAppInfo,
    checked: Boolean,
    iconCache: LruCache<String, ImageBitmap>,
    onToggle: () -> Unit
) {
    val context = LocalContext.current
    val cachedIcon = remember(app.packageName) { iconCache.get(app.packageName) }
    val iconBitmap by produceState<ImageBitmap?>(
        initialValue = cachedIcon,
        key1 = app.packageName
    ) {
        if (value != null) return@produceState
        val decoded = withContext(Dispatchers.IO) {
            runCatching {
                InstalledAppsProvider.loadAppIcon(context, app.packageName)
                    ?.toBitmap(width = 96, height = 96)
                    ?.asImageBitmap()
            }.getOrNull()
        }
        if (decoded != null) {
            iconCache.put(app.packageName, decoded)
            value = decoded
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 56.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onToggle)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
            modifier = Modifier.size(40.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                val bmp = iconBitmap
                if (bmp != null) {
                    Image(
                        bitmap = bmp,
                        contentDescription = null,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(4.dp)
                            .clip(RoundedCornerShape(8.dp))
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.Android,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = app.label,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = app.packageName,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(modifier = Modifier.width(8.dp))

        Checkbox(
            checked = checked,
            onCheckedChange = null
        )
    }
}
