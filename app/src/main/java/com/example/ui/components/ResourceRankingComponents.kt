package com.example.ui.components

import android.graphics.drawable.Drawable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.CellTower
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ElectricBolt
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Leaderboard
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.WorkspacePremium
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.RankedAppEntry
import com.example.domain.RankingAchievementBadge
import com.example.domain.RankingAchievements
import com.example.domain.RankingPeriod
import com.example.domain.RankingProfile
import com.example.domain.ResourceChampionBadge
import com.example.domain.ResourceChampions
import com.example.domain.ResourceRankingEngine
import com.example.domain.ResourceScoringCoefficients
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.theme.MonoValueLarge
import com.example.ui.theme.MonoValueSmall
import com.example.ui.theme.OledBackground

@Composable
fun ResourceRankingToggleCard(
    enabled: Boolean,
    activeProfileName: String?,
    onToggle: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    TelemetryCard(
        modifier = modifier.testTag("ranking_toggle_card"),
        borderColor = if (enabled) tc.amber.copy(alpha = 0.45f) else tc.cardBorder.copy(alpha = 0.8f),
        contentPadding = PaddingValues(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f).padding(end = 8.dp)
            ) {
                GuruIconCircle(
                    icon = Icons.Filled.Leaderboard,
                    tint = if (enabled) tc.amber else tc.textMuted,
                    size = 34.dp,
                    iconSize = 18.dp
                )
                Column {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "Resource Ranking Engine",
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        QualityTag(
                            text = if (enabled) "ON" else "OFF",
                            accent = if (enabled) tc.emerald else tc.textMuted
                        )
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = if (enabled && activeProfileName != null) {
                            "Active profile: $activeProfileName • Score = (T×a + E×b + M×c + W×d) × e"
                        } else {
                            "Ranks installed apps using your own mathematical formula. Independent of core monitors."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = tc.textMuted
                    )
                }
            }
            Switch(
                checked = enabled,
                onCheckedChange = onToggle,
                modifier = Modifier.testTag("ranking_master_switch")
            )
        }
    }
}

@Composable
fun ResourceRankingDisabledCard(
    onEnable: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    TelemetryCard(modifier = modifier.testTag("ranking_disabled_card")) {
        EmptyTelemetryState(
            icon = Icons.Filled.PowerSettingsNew,
            title = "Resource Ranking System is Disabled",
            subtitle = "Ranking calculations, leaderboard queries, and achievement tracking are suspended to save CPU & battery. Your screen-time, battery, mobile data, and Wi-Fi monitoring continue collecting data normally and will populate rankings as soon as you re-enable."
        )
        Spacer(Modifier.height(10.dp))
        Button(
            onClick = onEnable,
            colors = ButtonDefaults.buttonColors(
                containerColor = tc.amber,
                contentColor = OledBackground
            ),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("enable_resource_ranking_button")
        ) {
            Text(
                text = "Enable Resource Ranking",
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
fun ResourceRankingProfilesAndFormulaCard(
    coefficients: ResourceScoringCoefficients,
    activeProfileId: String,
    profiles: List<RankingProfile>,
    onSelectProfile: (String) -> Unit,
    onSaveCustomProfile: (String) -> Unit,
    onDeleteCustomProfile: (String) -> Unit,
    onUpdateCoefficients: (ResourceScoringCoefficients) -> Unit,
    onRestoreDefaults: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    var expanded by rememberSaveable { mutableStateOf(true) }
    var showSaveDialog by remember { mutableStateOf(false) }

    TelemetryCard(
        modifier = modifier.testTag("ranking_config_card"),
        borderColor = tc.amber.copy(alpha = 0.30f),
        contentPadding = PaddingValues(14.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .clickable { expanded = !expanded }
                .padding(vertical = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                GuruIconCircle(Icons.Filled.Tune, tc.amber, size = 30.dp, iconSize = 16.dp)
                Column {
                    Text("Scoring Profiles & Formula", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "Score = (T×${ResourceRankingEngine.formatCoeff(coefficients.a)} + E×${ResourceRankingEngine.formatCoeff(coefficients.b)} + M×${ResourceRankingEngine.formatCoeff(coefficients.c)} + W×${ResourceRankingEngine.formatCoeff(coefficients.d)}) × ${ResourceRankingEngine.formatCoeff(coefficients.e)}",
                        style = MonoValueSmall.copy(fontSize = 10.5.sp),
                        color = tc.amber,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Icon(
                imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                contentDescription = if (expanded) "Collapse formula controls" else "Expand formula controls",
                tint = tc.textMuted
            )
        }

        Spacer(Modifier.height(10.dp))
        Text("Saved Custom Profiles", style = MaterialTheme.typography.labelMedium, color = tc.textMuted)
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (profiles.isEmpty()) {
                Text(
                    text = "No saved profiles yet",
                    style = MaterialTheme.typography.bodySmall,
                    color = tc.textMuted,
                    modifier = Modifier.padding(end = 6.dp)
                )
            } else {
                profiles.forEach { profile ->
                    val selected = profile.id == activeProfileId
                    FilterChip(
                        selected = selected,
                        onClick = { onSelectProfile(profile.id) },
                        label = { Text(profile.name, style = MaterialTheme.typography.labelSmall) },
                        trailingIcon = {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = "Delete profile ${profile.name}",
                                modifier = Modifier
                                    .size(16.dp)
                                    .clickable { onDeleteCustomProfile(profile.id) }
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = tc.amber.copy(alpha = 0.22f),
                            selectedLabelColor = tc.amber
                        ),
                        modifier = Modifier.testTag("ranking_profile_${profile.id}")
                    )
                }
            }
            OutlinedButton(
                onClick = { showSaveDialog = true },
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                modifier = Modifier.testTag("ranking_save_profile_button")
            ) {
                Icon(Icons.Filled.BookmarkAdd, contentDescription = null, modifier = Modifier.size(14.dp), tint = tc.cyan)
                Spacer(Modifier.width(4.dp))
                Text("Save Profile", style = MaterialTheme.typography.labelSmall, color = tc.cyan)
            }
        }

        if (expanded) {
            Spacer(Modifier.height(10.dp))
            HorizontalDivider(color = tc.cardBorder.copy(alpha = 0.45f))
            Spacer(Modifier.height(10.dp))

            var aText by remember { mutableStateOf(ResourceRankingEngine.formatCoeff(coefficients.a)) }
            var bText by remember { mutableStateOf(ResourceRankingEngine.formatCoeff(coefficients.b)) }
            var cText by remember { mutableStateOf(ResourceRankingEngine.formatCoeff(coefficients.c)) }
            var dText by remember { mutableStateOf(ResourceRankingEngine.formatCoeff(coefficients.d)) }
            var eText by remember { mutableStateOf(ResourceRankingEngine.formatCoeff(coefficients.e)) }

            LaunchedEffect(coefficients) {
                if (aText.toDoubleOrNull() != coefficients.a) aText = ResourceRankingEngine.formatCoeff(coefficients.a)
                if (bText.toDoubleOrNull() != coefficients.b) bText = ResourceRankingEngine.formatCoeff(coefficients.b)
                if (cText.toDoubleOrNull() != coefficients.c) cText = ResourceRankingEngine.formatCoeff(coefficients.c)
                if (dText.toDoubleOrNull() != coefficients.d) dText = ResourceRankingEngine.formatCoeff(coefficients.d)
                if (eText.toDoubleOrNull() != coefficients.e) eText = ResourceRankingEngine.formatCoeff(coefficients.e)
            }

            CoefficientEditorRow(
                symbol = "a",
                title = "Screen-On Time Weight (T in s)",
                textValue = aText,
                numericValue = coefficients.a,
                accent = tc.cyan,
                testTagPrefix = "ranking_coeff_a",
                onTextChange = { raw ->
                    aText = raw
                    raw.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 }?.let { v ->
                        onUpdateCoefficients(coefficients.copy(a = v))
                    }
                },
                onStep = { delta ->
                    val next = (coefficients.a + delta).coerceAtLeast(0.0)
                    aText = ResourceRankingEngine.formatCoeff(next)
                    onUpdateCoefficients(coefficients.copy(a = next))
                }
            )
            Spacer(Modifier.height(8.dp))
            CoefficientEditorRow(
                symbol = "b",
                title = "Energy Weight (E in Joules)",
                textValue = bText,
                numericValue = coefficients.b,
                accent = tc.amber,
                testTagPrefix = "ranking_coeff_b",
                onTextChange = { raw ->
                    bText = raw
                    raw.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 }?.let { v ->
                        onUpdateCoefficients(coefficients.copy(b = v))
                    }
                },
                onStep = { delta ->
                    val next = (coefficients.b + delta).coerceAtLeast(0.0)
                    bText = ResourceRankingEngine.formatCoeff(next)
                    onUpdateCoefficients(coefficients.copy(b = next))
                }
            )
            Spacer(Modifier.height(8.dp))
            CoefficientEditorRow(
                symbol = "c",
                title = "Mobile Data Weight (M in MB)",
                textValue = cText,
                numericValue = coefficients.c,
                accent = tc.mobile,
                testTagPrefix = "ranking_coeff_c",
                onTextChange = { raw ->
                    cText = raw
                    raw.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 }?.let { v ->
                        onUpdateCoefficients(coefficients.copy(c = v))
                    }
                },
                onStep = { delta ->
                    val next = (coefficients.c + delta).coerceAtLeast(0.0)
                    cText = ResourceRankingEngine.formatCoeff(next)
                    onUpdateCoefficients(coefficients.copy(c = next))
                }
            )
            Spacer(Modifier.height(8.dp))
            CoefficientEditorRow(
                symbol = "d",
                title = "Wi-Fi Data Weight (W in MB)",
                textValue = dText,
                numericValue = coefficients.d,
                accent = tc.wifi,
                testTagPrefix = "ranking_coeff_d",
                onTextChange = { raw ->
                    dText = raw
                    raw.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 }?.let { v ->
                        onUpdateCoefficients(coefficients.copy(d = v))
                    }
                },
                onStep = { delta ->
                    val next = (coefficients.d + delta).coerceAtLeast(0.0)
                    dText = ResourceRankingEngine.formatCoeff(next)
                    onUpdateCoefficients(coefficients.copy(d = next))
                }
            )
            Spacer(Modifier.height(8.dp))
            CoefficientEditorRow(
                symbol = "e",
                title = "Final Score Multiplier",
                textValue = eText,
                numericValue = coefficients.e,
                accent = tc.coral,
                testTagPrefix = "ranking_coeff_e",
                isMultiplier = true,
                onTextChange = { raw ->
                    eText = raw
                    raw.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 }?.let { v ->
                        onUpdateCoefficients(coefficients.copy(e = v))
                    }
                },
                onStep = { delta ->
                    val next = (coefficients.e + delta).coerceAtLeast(0.0)
                    eText = ResourceRankingEngine.formatCoeff(next)
                    onUpdateCoefficients(coefficients.copy(e = next))
                }
            )

            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Exact units (s, J, MB). Set weight = 0 to exclude.",
                    style = MaterialTheme.typography.bodySmall,
                    color = tc.textMuted,
                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                )
                OutlinedButton(
                    onClick = {
                        aText = "1"
                        bText = "1"
                        cText = "1"
                        dText = "1"
                        eText = "1"
                        onRestoreDefaults()
                    },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.testTag("ranking_restore_defaults_button")
                ) {
                    Icon(Icons.Filled.RestartAlt, contentDescription = null, modifier = Modifier.size(16.dp), tint = tc.cyan)
                    Spacer(Modifier.width(4.dp))
                    Text("Reset Weights (1.0)", style = MaterialTheme.typography.labelSmall, color = tc.cyan)
                }
            }
        }
    }

    if (showSaveDialog) {
        var profileNameIn by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showSaveDialog = false },
            title = { Text("Save Ranking Profile") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Saves your current coefficients (a=${ResourceRankingEngine.formatCoeff(coefficients.a)}, b=${ResourceRankingEngine.formatCoeff(coefficients.b)}, c=${ResourceRankingEngine.formatCoeff(coefficients.c)}, d=${ResourceRankingEngine.formatCoeff(coefficients.d)}, e=${ResourceRankingEngine.formatCoeff(coefficients.e)}) as a reusable profile.",
                        style = MaterialTheme.typography.bodySmall,
                        color = tc.textMuted
                    )
                    OutlinedTextField(
                        value = profileNameIn,
                        onValueChange = { profileNameIn = it },
                        label = { Text("Profile Name") },
                        placeholder = { Text("e.g. Heavy Gaming / Low Data") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("save_profile_name_input")
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (profileNameIn.isNotBlank()) {
                            onSaveCustomProfile(profileNameIn)
                            showSaveDialog = false
                        }
                    },
                    modifier = Modifier.testTag("confirm_save_ranking_profile")
                ) { Text("Save", color = tc.cyan) }
            },
            dismissButton = {
                TextButton(onClick = { showSaveDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun CoefficientEditorRow(
    symbol: String,
    title: String,
    textValue: String,
    numericValue: Double,
    accent: Color,
    testTagPrefix: String,
    isMultiplier: Boolean = false,
    onTextChange: (String) -> Unit,
    onStep: (Double) -> Unit
) {
    val tc = LocalTelemetryColors.current
    val isInvalid = textValue.toDoubleOrNull()?.let { !it.isFinite() || it < 0.0 } ?: true
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(tc.cardElevated)
            .border(0.7.dp, if (numericValue == 0.0) tc.textMuted.copy(alpha = 0.35f) else accent.copy(alpha = 0.25f), RoundedCornerShape(12.dp))
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(CircleShape)
                .background(accent.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = symbol,
                style = MonoValueSmall.copy(fontWeight = FontWeight.Bold),
                color = accent
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (numericValue == 0.0) {
                Text(
                    text = if (isMultiplier) "Zero multiplier (Score = 0)" else "Excluded (weight = 0)",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = tc.coral
                )
            }
        }
        IconButton(
            onClick = { onStep(-0.5) },
            modifier = Modifier.size(48.dp).testTag("${testTagPrefix}_dec")
        ) {
            Icon(Icons.Filled.Remove, contentDescription = "Decrease $symbol", tint = tc.textMuted, modifier = Modifier.size(18.dp))
        }
        OutlinedTextField(
            value = textValue,
            onValueChange = { next ->
                val filtered = next.filter { it.isDigit() || it == '.' }
                if (filtered.count { it == '.' } <= 1) {
                    onTextChange(filtered)
                }
            },
            singleLine = true,
            isError = isInvalid,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            textStyle = MonoValueSmall.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
            modifier = Modifier.width(84.dp).testTag("${testTagPrefix}_input")
        )
        IconButton(
            onClick = { onStep(0.5) },
            modifier = Modifier.size(48.dp).testTag("${testTagPrefix}_inc")
        ) {
            Icon(Icons.Filled.Add, contentDescription = "Increase $symbol", tint = accent, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
fun ResourceRankingFilterAndControlsCard(
    period: RankingPeriod,
    includeSystemApps: Boolean,
    searchQuery: String,
    totalRankedCount: Int,
    onSelectPeriod: (RankingPeriod) -> Unit,
    onToggleIncludeSystem: (Boolean) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    TelemetryCard(modifier = modifier.testTag("ranking_filter_card"), contentPadding = PaddingValues(14.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Measurement Period", style = MaterialTheme.typography.titleMedium)
            QualityTag("$totalRankedCount apps", tc.cyan)
        }
        Spacer(Modifier.height(8.dp))
        val mappedState = remember(period) {
            when (period) {
                RankingPeriod.TODAY, RankingPeriod.LAST_24_HOURS ->
                    com.example.domain.TimeFilterState(com.example.domain.StandardTimePreset.TODAY, offset = 0)
                RankingPeriod.LAST_7_DAYS ->
                    com.example.domain.TimeFilterState(com.example.domain.StandardTimePreset.LAST_X_DAYS, lastXDays = 7, offset = 0)
                RankingPeriod.LAST_30_DAYS ->
                    com.example.domain.TimeFilterState(com.example.domain.StandardTimePreset.LAST_X_DAYS, lastXDays = 30, offset = 0)
                RankingPeriod.MONTHLY ->
                    com.example.domain.TimeFilterState(com.example.domain.StandardTimePreset.THIS_MONTH, offset = 0)
                RankingPeriod.YEARLY ->
                    com.example.domain.TimeFilterState(com.example.domain.StandardTimePreset.THIS_YEAR, offset = 0)
                RankingPeriod.ALL_TIME ->
                    com.example.domain.TimeFilterState(com.example.domain.StandardTimePreset.LIFETIME, offset = 0)
            }
        }
        var localStateRaw by androidx.compose.runtime.saveable.rememberSaveable {
            mutableStateOf(mappedState.encode())
        }
        val localState = com.example.domain.TimeFilterState.decode(localStateRaw, fallback = mappedState)
        var lastSentPeriod by remember { mutableStateOf<RankingPeriod?>(period) }
        androidx.compose.runtime.LaunchedEffect(period) {
            if (period != lastSentPeriod) {
                localStateRaw = mappedState.encode()
                lastSentPeriod = period
            }
        }
        StandardTimeFilterBar(
            state = localState,
            onStateChange = { next ->
                localStateRaw = next.encode()
                val mapped = when (next.type) {
                    com.example.domain.StandardTimePreset.TODAY -> RankingPeriod.TODAY
                    com.example.domain.StandardTimePreset.THIS_WEEK -> RankingPeriod.LAST_7_DAYS
                    com.example.domain.StandardTimePreset.LAST_X_DAYS -> when {
                        next.lastXDays <= 1 -> RankingPeriod.TODAY
                        next.lastXDays <= 10 -> RankingPeriod.LAST_7_DAYS
                        next.lastXDays <= 45 -> RankingPeriod.LAST_30_DAYS
                        next.lastXDays <= 180 -> RankingPeriod.MONTHLY
                        else -> RankingPeriod.YEARLY
                    }
                    com.example.domain.StandardTimePreset.THIS_MONTH -> RankingPeriod.MONTHLY
                    com.example.domain.StandardTimePreset.THIS_YEAR -> RankingPeriod.YEARLY
                    com.example.domain.StandardTimePreset.LIFETIME -> RankingPeriod.ALL_TIME
                    com.example.domain.StandardTimePreset.DATE_RANGE -> RankingPeriod.ALL_TIME
                }
                lastSentPeriod = mapped
                onSelectPeriod(mapped)
            },
            testTagPrefix = "ranking_period"
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = searchQuery,
            onValueChange = onSearchQueryChange,
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            placeholder = { Text("Search ranked apps…") },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth().testTag("ranking_search_input")
        )
        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Include system apps", style = MaterialTheme.typography.bodyMedium)
            Switch(
                checked = includeSystemApps,
                onCheckedChange = onToggleIncludeSystem,
                modifier = Modifier.testTag("ranking_include_system_switch")
            )
        }
    }
}

@Composable
fun ResourceChampionsAndAchievementsCard(
    periodLabel: String,
    champions: ResourceChampions,
    achievements: RankingAchievements,
    iconResolver: (String) -> Drawable?,
    onOpenAppDetail: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    val championEntries = listOfNotNull(
        champions.overallChampion?.let { Triple(it, Icons.Filled.Leaderboard, tc.appForeground) },
        champions.screenTimeChampion?.let { Triple(it, Icons.Filled.Schedule, tc.cyan) },
        champions.energyChampion?.let { Triple(it, Icons.Filled.ElectricBolt, tc.amber) },
        champions.mobileDataChampion?.let { Triple(it, Icons.Filled.CellTower, tc.mobile) },
        champions.wifiChampion?.let { Triple(it, Icons.Filled.Wifi, tc.wifi) }
    )
    val achievementEntries = listOfNotNull(
        achievements.dailyChampion?.let { Triple(it, Icons.Filled.EmojiEvents, tc.amber) },
        achievements.weeklyChampion?.let { Triple(it, Icons.Filled.Leaderboard, tc.appForeground) },
        achievements.biggestClimber?.let { Triple(it, Icons.AutoMirrored.Filled.TrendingUp, tc.emerald) },
        achievements.hallOfFame?.let { Triple(it, Icons.Filled.WorkspacePremium, tc.amber) }
    )

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (championEntries.isNotEmpty()) {
            TelemetryCard(contentPadding = PaddingValues(14.dp), modifier = Modifier.testTag("ranking_champions_card")) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Resource Champions", style = MaterialTheme.typography.titleMedium)
                    QualityTag(periodLabel, tc.amber)
                }
                Spacer(Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    championEntries.forEach { (badge, icon, accent) ->
                        ChampionRowItem(
                            badge = badge,
                            icon = icon,
                            accent = accent,
                            iconDrawable = iconResolver(badge.packageName),
                            onClick = { onOpenAppDetail(badge.packageName) }
                        )
                    }
                }
            }
        }

        if (achievementEntries.isNotEmpty()) {
            TelemetryCard(contentPadding = PaddingValues(14.dp), modifier = Modifier.testTag("ranking_achievements_card")) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Milestones & Achievements", style = MaterialTheme.typography.titleMedium)
                    QualityTag("${achievementEntries.size} active", tc.emerald)
                }
                Spacer(Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    achievementEntries.forEach { (ach, icon, accent) ->
                        AchievementRowItem(
                            badge = ach,
                            icon = icon,
                            accent = accent,
                            iconDrawable = iconResolver(ach.packageName),
                            onClick = { onOpenAppDetail(ach.packageName) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ChampionRowItem(
    badge: ResourceChampionBadge,
    icon: ImageVector,
    accent: Color,
    iconDrawable: Drawable?,
    onClick: () -> Unit
) {
    val tc = LocalTelemetryColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(tc.cardElevated)
            .border(0.8.dp, accent.copy(alpha = 0.28f), RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        GuruIconCircle(icon = icon, tint = accent, size = 30.dp, iconSize = 16.dp)
        AppIconBadge(iconDrawable, badge.appName, sizeDp = 30)
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = badge.categoryTitle,
                style = MaterialTheme.typography.labelSmall,
                color = accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = badge.appName,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = badge.detailText,
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                color = tc.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Text(
            text = badge.metricValueFormatted,
            style = MonoValueSmall.copy(fontWeight = FontWeight.Bold),
            color = accent
        )
    }
}

@Composable
private fun AchievementRowItem(
    badge: RankingAchievementBadge,
    icon: ImageVector,
    accent: Color,
    iconDrawable: Drawable?,
    onClick: () -> Unit
) {
    val tc = LocalTelemetryColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(accent.copy(alpha = 0.08f))
            .border(0.8.dp, accent.copy(alpha = 0.32f), RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        GuruIconCircle(icon = icon, tint = accent, size = 30.dp, iconSize = 16.dp)
        AppIconBadge(iconDrawable, badge.appName, sizeDp = 30)
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = badge.title,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                color = accent
            )
            Text(
                text = badge.appName,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = badge.subtitle,
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                color = tc.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Text(
            text = badge.highlightValue,
            style = MonoValueSmall.copy(fontWeight = FontWeight.Bold),
            color = accent
        )
    }
}

@Composable
fun RankedAppLeaderboardCard(
    entry: RankedAppEntry,
    coefficients: ResourceScoringCoefficients,
    topScore: Double,
    iconDrawable: Drawable?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    val rankAccent = when (entry.rank) {
        1 -> tc.amber
        2 -> tc.cyan
        3 -> tc.emerald
        else -> tc.textMuted
    }

    TelemetryCard(
        onClick = onClick,
        borderColor = if (entry.rank <= 3) rankAccent.copy(alpha = 0.35f) else null,
        contentPadding = PaddingValues(14.dp),
        modifier = modifier.testTag("ranked_app_card_${entry.packageName}")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(rankAccent.copy(alpha = if (entry.rank <= 3) 0.20f else 0.12f))
                    .border(0.8.dp, rankAccent.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 8.dp, vertical = 5.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "#${entry.rank}",
                    style = MonoValueSmall.copy(fontWeight = FontWeight.Bold, fontSize = 12.sp),
                    color = if (entry.rank <= 3) rankAccent else MaterialTheme.colorScheme.onSurface
                )
            }
            AppIconBadge(iconDrawable, entry.appName, sizeDp = 38)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = entry.appName,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = entry.packageName,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = tc.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = ResourceRankingEngine.formatScore(entry.finalScore),
                    style = MonoValueLarge.copy(fontSize = 18.sp),
                    color = if (entry.rank <= 3) rankAccent else tc.cyan
                )
                Text(
                    text = "score",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                    color = tc.textMuted
                )
            }
            Icon(Icons.Filled.ChevronRight, contentDescription = "View app details", tint = tc.textMuted, modifier = Modifier.size(18.dp))
        }

        val screenTimePoints = entry.screenTimeContribution * entry.multiplierE
        val energyPoints = entry.energyContribution * entry.multiplierE
        val mobilePoints = entry.mobileContribution * entry.multiplierE
        val wifiPoints = entry.wifiContribution * entry.multiplierE

        Spacer(Modifier.height(10.dp))
        RankedContributorProgressBar(
            screenTimeContribution = screenTimePoints,
            energyContribution = energyPoints,
            mobileContribution = mobilePoints,
            wifiContribution = wifiPoints,
            screenTimeColor = tc.cyan,
            energyColor = tc.amber,
            mobileColor = tc.mobile,
            wifiColor = tc.wifi
        )
        Spacer(Modifier.height(10.dp))

        // Narrow pipe card: top line = icon + value + unit; bottom line = corresponding points
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
                .clip(RoundedCornerShape(10.dp))
                .background(tc.cardElevated)
                .border(0.8.dp, tc.cardBorder.copy(alpha = 0.78f), RoundedCornerShape(10.dp))
                .padding(horizontal = 6.dp, vertical = 7.dp)
                .testTag("ranked_pipe_bar_${entry.packageName}"),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RankedPipeStatCell(
                icon = Icons.Filled.Schedule,
                contentDescription = "Screen time",
                valueText = formatCompactRankingSeconds(entry.screenTimeSeconds),
                pointsText = formatCompactRankingPoints(screenTimePoints),
                hasPositivePoints = screenTimePoints > 0.0,
                available = true,
                accent = tc.cyan,
                modifier = Modifier.weight(1f)
            )
            RankedPipeDivider()
            RankedPipeStatCell(
                icon = Icons.Filled.ElectricBolt,
                contentDescription = "Energy",
                valueText = if (entry.energyAvailable) formatCompactRankingJoules(entry.energyJoules) else "—",
                pointsText = if (entry.energyAvailable) formatCompactRankingPoints(energyPoints) else "—",
                hasPositivePoints = entry.energyAvailable && energyPoints > 0.0,
                available = entry.energyAvailable,
                accent = tc.amber,
                modifier = Modifier.weight(1f)
            )
            RankedPipeDivider()
            RankedPipeStatCell(
                icon = Icons.Filled.CellTower,
                contentDescription = "Mobile data",
                valueText = if (entry.mobileDataAvailable) formatCompactRankingMb(entry.mobileDataMb) else "—",
                pointsText = if (entry.mobileDataAvailable) formatCompactRankingPoints(mobilePoints) else "—",
                hasPositivePoints = entry.mobileDataAvailable && mobilePoints > 0.0,
                available = entry.mobileDataAvailable,
                accent = tc.mobile,
                modifier = Modifier.weight(1f)
            )
            RankedPipeDivider()
            RankedPipeStatCell(
                icon = Icons.Filled.Wifi,
                contentDescription = "Wi-Fi data",
                valueText = if (entry.wifiDataAvailable) formatCompactRankingMb(entry.wifiDataMb) else "—",
                pointsText = if (entry.wifiDataAvailable) formatCompactRankingPoints(wifiPoints) else "—",
                hasPositivePoints = entry.wifiDataAvailable && wifiPoints > 0.0,
                available = entry.wifiDataAvailable,
                accent = tc.wifi,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun RankedContributorProgressBar(
    screenTimeContribution: Double,
    energyContribution: Double,
    mobileContribution: Double,
    wifiContribution: Double,
    screenTimeColor: Color,
    energyColor: Color,
    mobileColor: Color,
    wifiColor: Color,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    val contributors = listOf(
        screenTimeContribution.coerceAtLeast(0.0) to screenTimeColor,
        energyContribution.coerceAtLeast(0.0) to energyColor,
        mobileContribution.coerceAtLeast(0.0) to mobileColor,
        wifiContribution.coerceAtLeast(0.0) to wifiColor
    ).filter { it.first > 0.0 }
    val totalContribution = contributors.sumOf { it.first }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(7.dp)
            .clip(RoundedCornerShape(50))
            .background(tc.cardBorder.copy(alpha = 0.45f))
    ) {
        if (totalContribution > 0.0) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(50))
            ) {
                contributors.forEachIndexed { idx, (value, color) ->
                    if (idx > 0) {
                        Box(
                            modifier = Modifier
                                .width(1.5.dp)
                                .fillMaxHeight()
                                .background(MaterialTheme.colorScheme.surface)
                        )
                    }
                    val segmentWeight = (value / totalContribution).toFloat().coerceAtLeast(0.015f)
                    Box(
                        modifier = Modifier
                            .weight(segmentWeight)
                            .fillMaxHeight()
                            .background(color)
                    )
                }
            }
        }
    }
}

@Composable
private fun RankedPipeDivider() {
    val tc = LocalTelemetryColors.current
    Box(
        modifier = Modifier
            .padding(horizontal = 3.dp, vertical = 2.dp)
            .width(1.dp)
            .fillMaxHeight()
            .background(tc.cardBorder.copy(alpha = 0.85f))
    )
}

@Composable
private fun RankedPipeStatCell(
    icon: ImageVector,
    contentDescription: String,
    valueText: String,
    pointsText: String,
    hasPositivePoints: Boolean,
    available: Boolean,
    accent: Color,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    Column(
        modifier = modifier.padding(horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = if (available) accent else tc.textMuted.copy(alpha = 0.65f),
                modifier = Modifier.size(12.dp)
            )
            Spacer(Modifier.width(3.dp))
            Text(
                text = valueText,
                style = MonoValueSmall.copy(
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = if (available) MaterialTheme.colorScheme.onSurface else tc.textMuted,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.height(2.dp))
        Text(
            text = pointsText,
            style = MonoValueSmall.copy(
                fontSize = 9.5.sp,
                fontWeight = if (hasPositivePoints) FontWeight.Bold else FontWeight.Medium
            ),
            color = when {
                !available -> tc.textMuted.copy(alpha = 0.65f)
                hasPositivePoints -> accent
                else -> tc.textMuted
            },
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private fun formatCompactRankingPoints(points: Double): String {
    val safe = if (points.isFinite() && points >= 0.0) points else 0.0
    return when {
        safe == 0.0 -> "0 pts"
        safe >= 1_000_000.0 -> String.format(java.util.Locale.US, "%.1fM pts", safe / 1_000_000.0)
        safe >= 10_000.0 -> String.format(java.util.Locale.US, "%.1fk pts", safe / 1_000.0)
        safe >= 1_000.0 -> String.format(java.util.Locale.US, "%.1fk pts", safe / 1_000.0)
        safe >= 100.0 -> String.format(java.util.Locale.US, "%.0f pts", safe)
        safe >= 10.0 -> String.format(java.util.Locale.US, "%.1f pts", safe)
        else -> String.format(java.util.Locale.US, "%.2f pts", safe)
    }
}

private fun formatCompactRankingSeconds(seconds: Double): String {
    val safe = if (seconds.isFinite() && seconds >= 0.0) seconds else 0.0
    return when {
        safe >= 1_000_000.0 -> String.format(java.util.Locale.US, "%.1fM s", safe / 1_000_000.0)
        safe >= 1_000.0 -> String.format(java.util.Locale.US, "%.1fk s", safe / 1_000.0)
        else -> String.format(java.util.Locale.US, "%.0f s", safe)
    }
}

private fun formatCompactRankingJoules(joules: Double): String {
    val safe = if (joules.isFinite() && joules >= 0.0) joules else 0.0
    return when {
        safe >= 1_000_000.0 -> String.format(java.util.Locale.US, "%.1f MJ", safe / 1_000_000.0)
        safe >= 1_000.0 -> String.format(java.util.Locale.US, "%.1f kJ", safe / 1_000.0)
        safe >= 10.0 -> String.format(java.util.Locale.US, "%.0f J", safe)
        else -> String.format(java.util.Locale.US, "%.1f J", safe)
    }
}

private fun formatCompactRankingMb(mb: Double): String {
    val safe = if (mb.isFinite() && mb >= 0.0) mb else 0.0
    return when {
        safe >= 1024.0 * 1024.0 -> String.format(java.util.Locale.US, "%.1f TB", safe / (1024.0 * 1024.0))
        safe >= 10240.0 -> String.format(java.util.Locale.US, "%.1f GB", safe / 1024.0)
        safe >= 1024.0 -> String.format(java.util.Locale.US, "%.2f GB", safe / 1024.0)
        safe >= 100.0 -> String.format(java.util.Locale.US, "%.0f MB", safe)
        safe >= 10.0 -> String.format(java.util.Locale.US, "%.1f MB", safe)
        safe > 0.0 -> String.format(java.util.Locale.US, "%.1f MB", safe)
        else -> "0 MB"
    }
}


