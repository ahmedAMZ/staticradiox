package com.staticradio.app.ui.discover

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.staticradio.app.data.local.StationDao
import com.staticradio.app.data.settings.SettingsRepository
import com.staticradio.app.ui.common.KnownCountries
import com.staticradio.app.ui.common.KnownLanguages
import com.staticradio.app.ui.common.LocalPlayerBarBottomInset
import java.text.DateFormat
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DiscoverScreen(
    settingsRepository: SettingsRepository,
    stationDao: StationDao,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current.applicationContext
    val viewModel: DiscoverViewModel = viewModel(
        factory = DiscoverViewModel.Factory(context, settingsRepository, stationDao)
    )
    val config by viewModel.config.collectAsState()
    val autoEnabled by viewModel.autoEnabled.collectAsState()
    val lastRun by viewModel.lastRun.collectAsState()
    val blockedCount by viewModel.blockedCount.collectAsState()
    val running by viewModel.running.collectAsState()
    val progress by viewModel.progress.collectAsState()
    val result by viewModel.result.collectAsState()
    val error by viewModel.error.collectAsState()

    var pickingCountries by remember { mutableStateOf(false) }
    var pickingLanguages by remember { mutableStateOf(false) }

    if (pickingCountries) {
        MultiSelectDialog(
            title = "Countries",
            options = KnownCountries.all.map { (code, name) -> code to name },
            initiallySelected = config.countryCodes.toSet(),
            onConfirm = { viewModel.setCountries(it); pickingCountries = false },
            onDismiss = { pickingCountries = false }
        )
    }
    if (pickingLanguages) {
        MultiSelectDialog(
            title = "Languages",
            options = KnownLanguages.all.map { it to it },
            initiallySelected = config.languages.toSet(),
            onConfirm = { viewModel.setLanguages(it); pickingLanguages = false },
            onDismiss = { pickingLanguages = false }
        )
    }

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Auto-add stations") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background)
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .padding(innerPadding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp)
                .padding(bottom = 24.dp + LocalPlayerBarBottomInset.current),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                "Pick countries and/or languages and STATIC searches the public radio directories, then saves the most popular working stations for you — already grouped by country and language (use the Filter button on the home screen).",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            SectionLabel("Countries")
            ChipsOrHint(
                items = config.countryCodes.map { it to (KnownCountries.nameForCode(it) ?: it) },
                emptyHint = "Any country",
                onRemove = { code -> viewModel.setCountries(config.countryCodes - code) }
            )
            OutlinedButton(onClick = { pickingCountries = true }) { Text("Choose countries") }

            SectionLabel("Languages")
            ChipsOrHint(
                items = config.languages.map { it to it },
                emptyHint = "Any language",
                onRemove = { lang -> viewModel.setLanguages(config.languages - lang) }
            )
            OutlinedButton(onClick = { pickingLanguages = true }) { Text("Choose languages") }

            val combos = maxOf(config.countryCodes.size, 1) * maxOf(config.languages.size, 1)
            Text(
                "Each country × language pair is searched separately (max 60 pairs per run).",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            SectionLabel("Stations per search: ${config.limitPerCombo}")
            Slider(
                value = config.limitPerCombo.toFloat(),
                onValueChange = { viewModel.setLimit(it.toInt()) },
                valueRange = 10f..300f,
                steps = 28
            )
            Text(
                if (config.isEmpty) "Up to ${config.limitPerCombo} stations per search"
                else "Up to ${config.limitPerCombo * combos} stations this run (before duplicates are skipped)",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            SectionLabel("Minimum bitrate")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0 to "Any", 64 to "64k+", 96 to "96k+", 128 to "128k+").forEach { (value, label) ->
                    FilterChip(
                        selected = config.minBitrate == value,
                        onClick = { viewModel.setMinBitrate(value) },
                        label = { Text(label) }
                    )
                }
            }

            SectionLabel("Sources")
            SwitchRow("Radio Browser (recommended)", config.useRadioBrowser, viewModel::setUseRadioBrowser)
            SwitchRow("Radio Garden (country only, no language filter)", config.useRadioGarden, viewModel::setUseRadioGarden)

            Button(
                onClick = { viewModel.runNow() },
                enabled = !running,
                modifier = Modifier.fillMaxWidth()
            ) { Text(if (running) "Searching…" else "Find & add stations now") }

            if (running) {
                val p = progress
                LinearProgressIndicator(
                    progress = { if (p == null || p.totalSteps == 0) 0f else p.step.toFloat() / p.totalSteps },
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    if (p == null) "Starting…" else "${p.label} — ${p.addedSoFar} added",
                    style = MaterialTheme.typography.labelMedium
                )
                TextButton(onClick = viewModel::cancel) { Text("Stop") }
            }

            error?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            }
            result?.let { r ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        "Added ${r.added} new station(s), skipped ${r.duplicatesSkipped} already saved.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    if (r.addedByCountry.isNotEmpty()) {
                        Text(
                            r.addedByCountry.entries.joinToString("  ·  ") { (code, n) ->
                                "${KnownCountries.nameForCode(code) ?: code}: $n"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (r.failedRequests > 0) {
                        Text(
                            "${r.failedRequests} search(es) failed — run again later for the rest.",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            if (blockedCount > 0) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "$blockedCount deleted station(s) won't be added again",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = viewModel::clearBlocklist) { Text("Reset") }
                }
            }

            Spacer(Modifier.height(6.dp))
            SectionLabel("Automatic updates")
            SwitchRow("Check weekly for new stations", autoEnabled, viewModel::setAutoEnabled)
            Text(
                "Runs in the background about once a week (on a network connection, battery not low) with the choices above, and only adds stations that aren't saved yet.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (lastRun.first > 0L) {
                Text(
                    "Last run: ${DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(lastRun.first))} — ${lastRun.second} added",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text.uppercase(),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary
    )
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, modifier = Modifier.weight(1f).padding(end = 12.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun ChipsOrHint(items: List<Pair<String, String>>, emptyHint: String, onRemove: (String) -> Unit) {
    if (items.isEmpty()) {
        Text(emptyHint, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        items.forEach { (key, label) ->
            InputChip(
                selected = true,
                onClick = { onRemove(key) },
                label = { Text(label) },
                trailingIcon = { Icon(Icons.Default.Close, contentDescription = "Remove $label") }
            )
        }
    }
}

@Composable
private fun MultiSelectDialog(
    title: String,
    options: List<Pair<String, String>>,
    initiallySelected: Set<String>,
    onConfirm: (List<String>) -> Unit,
    onDismiss: () -> Unit
) {
    var selected by remember { mutableStateOf(initiallySelected) }
    var query by remember { mutableStateOf("") }
    val visible = remember(query, options) {
        if (query.isBlank()) options else options.filter { it.second.contains(query.trim(), ignoreCase = true) }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text("$title (${selected.size})") },
        text = {
            Column {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Search") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
                )
                LazyColumn(modifier = Modifier.heightIn(max = 360.dp)) {
                    items(visible, key = { it.first }) { (key, label) ->
                        val isSelected = key in selected
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = isSelected,
                                onCheckedChange = { checked ->
                                    selected = if (checked) selected + key else selected - key
                                }
                            )
                            Text(label)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(options.map { it.first }.filter { it in selected }) }) { Text("Done") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
