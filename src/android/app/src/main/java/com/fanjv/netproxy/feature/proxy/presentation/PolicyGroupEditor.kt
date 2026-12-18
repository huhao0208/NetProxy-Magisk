package com.fanjv.netproxy.feature.proxy.presentation

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.AltRoute
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Speed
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
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fanjv.netproxy.R
import com.fanjv.netproxy.core.di.netProxyViewModel
import com.fanjv.netproxy.core.ui.component.ACard
import com.fanjv.netproxy.core.ui.component.AEmptyState
import com.fanjv.netproxy.core.ui.component.AField
import com.fanjv.netproxy.core.ui.component.AFilterChip
import com.fanjv.netproxy.core.ui.component.AHint
import com.fanjv.netproxy.core.ui.component.AIconBox
import com.fanjv.netproxy.core.ui.component.AOptionCard
import com.fanjv.netproxy.core.ui.component.APill
import com.fanjv.netproxy.core.ui.component.APrimaryButton
import com.fanjv.netproxy.core.ui.component.ARoundButton
import com.fanjv.netproxy.core.ui.component.ASearchField
import com.fanjv.netproxy.core.ui.component.ASectionTitle
import com.fanjv.netproxy.core.ui.component.ASecondaryButton
import com.fanjv.netproxy.core.ui.component.ASettingRow
import com.fanjv.netproxy.core.ui.component.ASwitchRow
import com.fanjv.netproxy.core.ui.component.ATopBar
import com.fanjv.netproxy.core.ui.component.AppBackground
import com.fanjv.netproxy.core.ui.component.AppBarButton
import com.fanjv.netproxy.core.ui.component.AppBottomSheet as OverlayBottomSheet
import com.fanjv.netproxy.core.ui.component.AppDialog as OverlayDialog
import com.fanjv.netproxy.core.ui.component.AppDialogButton
import com.fanjv.netproxy.core.ui.component.DialogActionRole
import com.fanjv.netproxy.core.ui.component.PillTone
import com.fanjv.netproxy.core.ui.resolve
import com.fanjv.netproxy.core.ui.theme.appColors
import com.fanjv.netproxy.feature.proxy.data.AUTO_POLICY_TAG
import com.fanjv.netproxy.feature.proxy.data.PolicyGroupDocument
import com.fanjv.netproxy.feature.proxy.data.PolicyGroupDraft
import com.fanjv.netproxy.feature.proxy.data.PolicyMemberOption
import com.fanjv.netproxy.feature.proxy.data.PolicyProviderOption
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Close1
import top.yukonga.miuix.kmp.icon.symbol.Delete
import top.yukonga.miuix.kmp.symbol.toImageVector

private enum class PolicyPickerKind {
    Members,
    Providers,
    DefaultMember,
}

private data class PolicyChoiceItem(
    val id: String,
    val title: String,
    val subtitle: String,
    val unavailable: Boolean = false,
)

@Composable
internal fun PolicyGroupEditorScreen(
    tag: String?,
    onBack: () -> Unit,
    viewModel: PolicyGroupEditorViewModel = netProxyViewModel(),
) {
    val state by viewModel.editor.collectAsStateWithLifecycle()
    LaunchedEffect(tag) { viewModel.openEditor(tag) }
    LaunchedEffect(state?.saved, state?.deleted) {
        if (state?.saved == true || state?.deleted == true) onBack()
    }

    val draft = state?.draft
    val document = state?.document
    val editing = tag != null
    val saving = state?.saving == true
    val enabled = !saving && state?.conflict != true
    val error = state?.error?.resolve().orEmpty()
    val change = viewModel::changeGroupDraft
    val p = appColors()
    val focus = LocalFocusManager.current
    var picker by rememberSaveable { mutableStateOf<PolicyPickerKind?>(null) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    var confirmDiscard by rememberSaveable { mutableStateOf(false) }

    val dirty = draft != null && document != null && draft != document.initial
    val requestBack = {
        when {
            saving -> Unit
            dirty -> confirmDiscard = true
            else -> onBack()
        }
    }
    BackHandler(saving || dirty) {
        if (!saving) confirmDiscard = true
    }

    val duplicateName = !editing && draft != null && document != null &&
        draft.tag.trim() in document.memberTags
    val defaultInvalid = draft != null && !draft.isDefaultValid()
    val validation = when {
        draft == null || document == null || saving -> null
        !editing && draft.tag.isBlank() -> stringResource(R.string.policy_editor_validation_name)
        duplicateName -> stringResource(R.string.policy_group_duplicate)
        !draft.hasMembers -> stringResource(R.string.policy_editor_validation_members)
        defaultInvalid -> stringResource(R.string.policy_editor_validation_default)
        else -> null
    }
    val canSubmit = state?.canSave == true

    AppBackground(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
            ATopBar(
                title = stringResource(if (editing) R.string.policy_edit_group else R.string.policy_add_group),
                onBack = requestBack,
                actions = {
                    if (editing && state?.canDelete == true) {
                        ARoundButton(
                            icon = MiuixIcons.Symbol.Delete.toImageVector(),
                            contentDescription = stringResource(R.string.policy_delete_current_group),
                            onClick = { confirmDelete = true },
                            size = 38.dp,
                            iconSize = 17.dp,
                            tint = p.red,
                        )
                    }
                },
            )

            if (state?.loading != false || draft == null || document == null) {
                if (state?.loading == false && error.isNotBlank()) {
                    Box(Modifier.fillMaxSize().padding(14.dp)) {
                        EditorErrorCard(
                            message = error,
                            canReload = true,
                            onReload = viewModel::reloadEditor,
                        )
                    }
                } else {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        InfiniteProgressIndicator()
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (error.isNotBlank()) {
                        item("error") {
                            EditorErrorCard(
                                message = error,
                                canReload = state?.conflict == true,
                                onReload = viewModel::reloadEditor,
                            )
                        }
                    }
                    item("summary") { PolicySummaryCard(draft) }
                    item("basics") {
                        BasicsCard(
                            draft = draft,
                            document = document,
                            editing = editing,
                            enabled = enabled,
                            duplicateName = duplicateName,
                            onChange = change,
                        )
                    }
                    item("members") {
                        MembersCard(
                            draft = draft,
                            document = document,
                            enabled = enabled,
                            onChange = change,
                            onPick = { kind ->
                                focus.clearFocus()
                                picker = kind
                            },
                        )
                    }
                    item("behavior") {
                        BehaviorCard(
                            draft = draft,
                            enabled = enabled,
                            defaultInvalid = defaultInvalid,
                            onChange = change,
                            onPickDefault = {
                                focus.clearFocus()
                                picker = PolicyPickerKind.DefaultMember
                            },
                        )
                    }
                    if (draft.useAll || draft.providers.isNotEmpty() ||
                        draft.include.isNotBlank() || draft.exclude.isNotBlank()
                    ) {
                        item("advanced") {
                            AdvancedCard(
                                draft = draft,
                                document = document,
                                enabled = enabled,
                                onChange = change,
                            )
                        }
                    }
                }
                Column(
                    Modifier.fillMaxWidth()
                        .background(p.backgroundBottom)
                        .navigationBarsPadding()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    if (validation != null) {
                        Text(
                            text = validation,
                            style = TextStyle(fontSize = 10.sp, lineHeight = 14.sp),
                            color = p.red,
                        )
                        Spacer(Modifier.height(6.dp))
                    }
                    APrimaryButton(
                        text = when {
                            saving -> stringResource(R.string.policy_editor_saving)
                            editing -> stringResource(R.string.policy_editor_save_changes)
                            else -> stringResource(R.string.policy_editor_create)
                        },
                        onClick = {
                            focus.clearFocus()
                            viewModel.saveEditor()
                        },
                        enabled = canSubmit && !saving,
                        icon = if (saving) null else Icons.Rounded.Check,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }

    if (draft != null && document != null) {
        picker?.let { kind ->
            when (kind) {
                PolicyPickerKind.Members -> PolicyMultiChoiceSheet(
                    title = stringResource(R.string.policy_group_members),
                    searchPlaceholder = stringResource(R.string.policy_editor_search_members),
                    entries = memberChoiceItems(document, draft),
                    initialSelected = draft.outbounds,
                    onDismiss = { picker = null },
                    onApply = { next ->
                        change { current ->
                            val updated = current.copy(outbounds = next)
                            updated.copy(
                                defaultMember = updated.defaultMember.takeIf { updated.isDefaultValid() }.orEmpty(),
                            )
                        }
                        picker = null
                    },
                )
                PolicyPickerKind.Providers -> PolicyMultiChoiceSheet(
                    title = stringResource(R.string.policy_group_providers),
                    searchPlaceholder = stringResource(R.string.policy_editor_search_providers),
                    entries = providerChoiceItems(document, draft),
                    initialSelected = draft.providers,
                    onDismiss = { picker = null },
                    onApply = { next ->
                        change { current ->
                            val updated = current.copy(providers = next)
                            updated.copy(
                                defaultMember = updated.defaultMember.takeIf { updated.isDefaultValid() }.orEmpty(),
                            )
                        }
                        picker = null
                    },
                )
                PolicyPickerKind.DefaultMember -> PolicyDefaultMemberSheet(
                    entries = defaultMemberItems(document, draft),
                    selected = draft.defaultMember,
                    onDismiss = { picker = null },
                    onApply = { next ->
                        change { it.copy(defaultMember = next) }
                        picker = null
                    },
                )
            }
        }
    }

    if (confirmDelete && tag != null) {
        OverlayDialog(
            show = true,
            title = stringResource(R.string.policy_delete_current_group),
            summary = stringResource(R.string.policy_delete_group_summary, tag),
            onDismissRequest = { if (!saving) confirmDelete = false },
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                AppDialogButton(
                    text = stringResource(R.string.common_cancel),
                    enabled = !saving,
                    modifier = Modifier.weight(1f),
                    onClick = { confirmDelete = false },
                )
                AppDialogButton(
                    text = stringResource(R.string.policy_delete_current_group),
                    enabled = !saving,
                    role = DialogActionRole.Destructive,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        confirmDelete = false
                        viewModel.deleteEditor()
                    },
                )
            }
        }
    }
    if (confirmDiscard) {
        OverlayDialog(
            show = true,
            title = stringResource(R.string.policy_editor_unsaved_title),
            summary = stringResource(R.string.policy_editor_unsaved_message),
            onDismissRequest = { confirmDiscard = false },
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                AppDialogButton(
                    text = stringResource(R.string.policy_editor_keep_editing),
                    modifier = Modifier.weight(1f),
                    onClick = { confirmDiscard = false },
                )
                AppDialogButton(
                    text = stringResource(R.string.policy_editor_discard),
                    role = DialogActionRole.Destructive,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        confirmDiscard = false
                        onBack()
                    },
                )
            }
        }
    }
}

@Composable
private fun PolicySummaryCard(draft: PolicyGroupDraft) {
    val p = appColors()
    val parts = buildList {
        if (draft.outbounds.isNotEmpty()) {
            add(stringResource(R.string.policy_editor_summary_members, draft.outbounds.size))
        }
        if (draft.useAll) {
            add(stringResource(R.string.policy_editor_summary_all_providers))
        } else if (draft.providers.isNotEmpty()) {
            add(stringResource(R.string.policy_editor_summary_providers, draft.providers.size))
        }
        if (draft.addAuto) add(stringResource(R.string.policy_editor_summary_auto))
    }
    val summary = if (parts.isEmpty()) stringResource(R.string.policy_group_no_sources) else parts.joinToString(" · ")
    ACard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AIconBox(
                icon = Icons.AutoMirrored.Rounded.AltRoute,
                size = 38.dp,
                iconSize = 19.dp,
                container = p.accentSoft,
                tint = p.accent,
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = draft.tag.ifBlank { stringResource(R.string.policy_editor_unnamed) },
                    style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight(750), lineHeight = 20.sp),
                    color = p.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = summary,
                    style = TextStyle(fontSize = 10.sp, lineHeight = 14.sp),
                    color = p.muted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            APill(text = policyTypeTitle(draft.type), tone = PillTone.Blue)
        }
    }
}

@Composable
private fun BasicsCard(
    draft: PolicyGroupDraft,
    document: PolicyGroupDocument,
    editing: Boolean,
    enabled: Boolean,
    duplicateName: Boolean,
    onChange: ((PolicyGroupDraft) -> PolicyGroupDraft) -> Unit,
) {
    val p = appColors()
    ACard {
        Column {
            ASectionTitle(icon = Icons.Rounded.Description, title = stringResource(R.string.basic_settings))
            Spacer(Modifier.height(12.dp))
            if (editing) {
                Text(
                    text = stringResource(R.string.policy_group_name),
                    style = TextStyle(fontSize = 11.sp, fontWeight = FontWeight(750)),
                    color = p.muted,
                )
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = draft.tag,
                        modifier = Modifier.weight(1f),
                        style = TextStyle(fontSize = 14.sp, fontWeight = FontWeight(750)),
                        color = p.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    APill(text = stringResource(R.string.policy_editor_name_locked), tone = PillTone.Neutral)
                }
            } else {
                AField(
                    label = stringResource(R.string.policy_group_name),
                    value = draft.tag,
                    onValueChange = { value -> onChange { it.copy(tag = value) } },
                    placeholder = stringResource(R.string.policy_editor_name_placeholder),
                    enabled = enabled,
                    isError = duplicateName,
                )
                if (duplicateName) {
                    Spacer(Modifier.height(6.dp))
                    FieldHint(stringResource(R.string.policy_group_duplicate), isError = true)
                }
            }
            Spacer(Modifier.height(16.dp))
            Text(
                text = stringResource(R.string.policy_group_type),
                style = TextStyle(fontSize = 11.sp, fontWeight = FontWeight(750)),
                color = p.muted,
            )
            Spacer(Modifier.height(8.dp))
            document.typeChoices.forEachIndexed { index, type ->
                AOptionCard(
                    title = policyTypeTitle(type),
                    subtitle = policyTypeDescription(type),
                    selected = draft.type == type,
                    enabled = enabled,
                    onClick = {
                        if (draft.type != type) {
                            onChange { current ->
                                val keepAuto = current.addAuto && type == "selector"
                                current.copy(
                                    type = type,
                                    addAuto = keepAuto,
                                    defaultMember = if (!keepAuto && current.defaultMember == AUTO_POLICY_TAG) {
                                        ""
                                    } else {
                                        current.defaultMember
                                    },
                                )
                            }
                        }
                    },
                )
                if (index != document.typeChoices.lastIndex) Spacer(Modifier.height(8.dp))
            }
            if (draft.type != document.initial.type) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = stringResource(R.string.policy_editor_type_switch_note),
                    style = TextStyle(fontSize = 10.sp, lineHeight = 14.sp),
                    color = p.amber,
                )
            }
        }
    }
}

@Composable
private fun MembersCard(
    draft: PolicyGroupDraft,
    document: PolicyGroupDocument,
    enabled: Boolean,
    onChange: ((PolicyGroupDraft) -> PolicyGroupDraft) -> Unit,
    onPick: (PolicyPickerKind) -> Unit,
) {
    val memberPreview = previewNames(draft.outbounds)
    val providerNames = draft.providers.map { tag ->
        document.providerOptions.firstOrNull { it.tag == tag }?.name?.ifBlank { tag } ?: tag
    }
    val providerPreview = previewNames(providerNames)
    val hasAutoOption = draft.type == "selector" && document.canAddAuto
    ACard(padding = PaddingValues(0.dp)) {
        Column {
            Box(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 6.dp),
            ) {
                ASectionTitle(
                    icon = Icons.AutoMirrored.Rounded.AltRoute,
                    title = stringResource(R.string.policy_group_sources),
                )
            }
            ASettingRow(
                icon = Icons.AutoMirrored.Rounded.AltRoute,
                title = stringResource(R.string.policy_group_members),
                subtitle = memberPreview.ifBlank { stringResource(R.string.policy_editor_members_hint) },
                trailingText = draft.outbounds.size.takeIf { it > 0 }?.toString(),
                onClick = if (enabled) ({ onPick(PolicyPickerKind.Members) }) else null,
                showChevron = enabled,
                divider = true,
            )
            ASwitchRow(
                icon = Icons.Rounded.Public,
                title = stringResource(R.string.policy_group_all_providers),
                subtitle = stringResource(
                    if (draft.useAll) R.string.policy_editor_all_providers_active
                    else R.string.policy_editor_all_providers_summary
                ),
                checked = draft.useAll,
                onCheckedChange = { value ->
                    onChange { current ->
                        val updated = current.copy(useAll = value)
                        updated.copy(
                            defaultMember = updated.defaultMember.takeIf { updated.isDefaultValid() }.orEmpty(),
                        )
                    }
                },
                enabled = enabled,
                divider = !draft.useAll || hasAutoOption,
            )
            if (!draft.useAll) {
                ASettingRow(
                    icon = Icons.Rounded.Router,
                    title = stringResource(R.string.policy_group_providers),
                    subtitle = providerPreview.ifBlank { stringResource(R.string.policy_editor_providers_hint) },
                    trailingText = draft.providers.size.takeIf { it > 0 }?.toString(),
                    onClick = if (enabled) ({ onPick(PolicyPickerKind.Providers) }) else null,
                    showChevron = enabled,
                    divider = hasAutoOption,
                )
            }
            if (hasAutoOption) {
                ASwitchRow(
                    icon = Icons.Rounded.Bolt,
                    title = stringResource(R.string.policy_add_auto),
                    subtitle = stringResource(R.string.policy_add_auto_summary),
                    checked = draft.addAuto,
                    onCheckedChange = { value ->
                        onChange { current ->
                            val updated = current.copy(addAuto = value)
                            updated.copy(
                                defaultMember = updated.defaultMember.takeIf { updated.isDefaultValid() }.orEmpty(),
                            )
                        }
                    },
                    enabled = enabled,
                    divider = false,
                )
            }
        }
    }
}

@Composable
private fun BehaviorCard(
    draft: PolicyGroupDraft,
    enabled: Boolean,
    defaultInvalid: Boolean,
    onChange: ((PolicyGroupDraft) -> PolicyGroupDraft) -> Unit,
    onPickDefault: () -> Unit,
) {
    val p = appColors()
    ACard(padding = PaddingValues(0.dp)) {
        Column {
            Box(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 6.dp),
            ) {
                ASectionTitle(icon = Icons.Rounded.Speed, title = stringResource(R.string.policy_group_behavior))
            }
            when (draft.type) {
                "selector" -> {
                    ASettingRow(
                        icon = Icons.Rounded.CheckCircle,
                        title = stringResource(R.string.policy_group_default),
                        subtitle = draft.defaultMember.ifBlank {
                            stringResource(R.string.policy_group_default_auto)
                        },
                        onClick = if (enabled) onPickDefault else null,
                        showChevron = enabled,
                        divider = false,
                    )
                    if (defaultInvalid) {
                        FieldHint(
                            text = stringResource(R.string.policy_editor_default_invalid),
                            isError = true,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                    }
                }
                "urltest" -> Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                ) {
                    AField(
                        label = stringResource(R.string.policy_group_test_url),
                        value = draft.testUrl,
                        onValueChange = { value -> onChange { it.copy(testUrl = value.trim()) } },
                        placeholder = "https://www.gstatic.com/generate_204",
                        enabled = enabled,
                    )
                    FieldHint(stringResource(R.string.policy_editor_test_url_hint))
                    Spacer(Modifier.height(12.dp))
                    AField(
                        label = stringResource(R.string.policy_group_test_interval),
                        value = draft.testInterval,
                        onValueChange = { value -> onChange { it.copy(testInterval = value.trim()) } },
                        placeholder = "3m",
                        keyboardType = KeyboardType.Ascii,
                        enabled = enabled,
                    )
                    FieldHint(stringResource(R.string.policy_editor_test_interval_hint))
                }
                else -> AHint(
                    text = stringResource(R.string.policy_editor_loadbalance_hint),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                )
            }
        }
    }
}

@Composable
private fun AdvancedCard(
    draft: PolicyGroupDraft,
    document: PolicyGroupDocument,
    enabled: Boolean,
    onChange: ((PolicyGroupDraft) -> PolicyGroupDraft) -> Unit,
) {
    val p = appColors()
    var expanded by rememberSaveable(document.originalTag) {
        mutableStateOf(document.initial.include.isNotBlank() || document.initial.exclude.isNotBlank())
    }
    val filterSummary = when {
        draft.include.isBlank() && draft.exclude.isBlank() ->
            stringResource(R.string.policy_editor_filter_summary)
        else -> buildList {
            if (draft.include.isNotBlank()) add(stringResource(R.string.policy_group_include))
            if (draft.exclude.isNotBlank()) add(stringResource(R.string.policy_group_exclude))
        }.joinToString(" · ")
    }
    ACard(padding = PaddingValues(0.dp)) {
        Column {
            Box(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 6.dp),
            ) {
                ASectionTitle(icon = Icons.Rounded.Settings, title = stringResource(R.string.inbound_advanced))
            }
            ASettingRow(
                icon = Icons.Rounded.Settings,
                title = stringResource(R.string.policy_group_filters),
                subtitle = filterSummary,
                onClick = { expanded = !expanded },
                trailing = {
                    Icon(
                        imageVector = if (expanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = p.muted,
                    )
                },
                divider = expanded,
            )
            if (expanded) {
                Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 12.dp)) {
                    AField(
                        label = stringResource(R.string.policy_group_include),
                        value = draft.include,
                        onValueChange = { value -> onChange { it.copy(include = value) } },
                        placeholder = stringResource(R.string.policy_editor_include_placeholder),
                        enabled = enabled,
                    )
                    Spacer(Modifier.height(10.dp))
                    AField(
                        label = stringResource(R.string.policy_group_exclude),
                        value = draft.exclude,
                        onValueChange = { value -> onChange { it.copy(exclude = value) } },
                        placeholder = stringResource(R.string.policy_editor_exclude_placeholder),
                        enabled = enabled,
                    )
                    FieldHint(stringResource(R.string.policy_editor_filter_help))
                }
            }
        }
    }
}

@Composable
private fun PolicyMultiChoiceSheet(
    title: String,
    searchPlaceholder: String,
    entries: List<PolicyChoiceItem>,
    initialSelected: List<String>,
    onDismiss: () -> Unit,
    onApply: (List<String>) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var checked by remember(entries, initialSelected) { mutableStateOf(initialSelected.distinct()) }
    var onlySelected by remember { mutableStateOf(false) }
    val needle = query.trim().lowercase()
    val filtered = entries.filter { item ->
        (!onlySelected || item.id in checked) &&
            (needle.isEmpty() || item.title.lowercase().contains(needle) ||
                item.subtitle.lowercase().contains(needle))
    }
    OverlayBottomSheet(
        show = true,
        title = title,
        onDismissRequest = onDismiss,
        startAction = {
            AppBarButton(onClick = onDismiss) {
                Icon(
                    MiuixIcons.Symbol.Close1.toImageVector(),
                    contentDescription = stringResource(R.string.common_cancel),
                )
            }
        },
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
            ASearchField(
                value = query,
                onValueChange = { query = it },
                placeholder = searchPlaceholder,
                icon = Icons.Rounded.Search,
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(R.string.policy_group_selected_count, checked.size),
                    modifier = Modifier.weight(1f),
                    style = TextStyle(fontSize = 10.sp, fontWeight = FontWeight(650)),
                    color = appColors().muted,
                )
                if (onlySelected || checked.isNotEmpty()) {
                    AFilterChip(
                        text = stringResource(R.string.policy_editor_only_selected),
                        selected = onlySelected,
                        onClick = { onlySelected = !onlySelected },
                    )
                    if (checked.isNotEmpty()) {
                        Text(
                            text = stringResource(R.string.policy_editor_clear),
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    checked = emptyList()
                                    onlySelected = false
                                }
                                .padding(horizontal = 6.dp, vertical = 8.dp),
                            style = TextStyle(fontSize = 10.sp, fontWeight = FontWeight(750)),
                            color = appColors().accent,
                        )
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            if (filtered.isEmpty()) {
                AEmptyState(
                    text = stringResource(
                        if (entries.isEmpty()) R.string.policy_group_no_choices else R.string.a_no_match
                    ),
                    modifier = Modifier.padding(vertical = 20.dp),
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(filtered, key = { it.id }) { item ->
                        val selected = item.id in checked
                        PolicyChoiceRow(
                            item = item,
                            checked = selected,
                            onClick = {
                                checked = if (selected) checked - item.id else checked + item.id
                            },
                        )
                    }
                }
            }
            APrimaryButton(
                text = stringResource(R.string.policy_editor_select_count, checked.size),
                onClick = { onApply(checked) },
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 12.dp),
            )
        }
    }
}

@Composable
private fun PolicyDefaultMemberSheet(
    entries: List<PolicyChoiceItem>,
    selected: String,
    onDismiss: () -> Unit,
    onApply: (String) -> Unit,
) {
    OverlayBottomSheet(
        show = true,
        title = stringResource(R.string.policy_editor_default_sheet_title),
        onDismissRequest = onDismiss,
        startAction = {
            AppBarButton(onClick = onDismiss) {
                Icon(
                    MiuixIcons.Symbol.Close1.toImageVector(),
                    contentDescription = stringResource(R.string.common_cancel),
                )
            }
        },
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(max = 420.dp),
                contentPadding = PaddingValues(bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(entries, key = { it.id }) { item ->
                    PolicyChoiceRow(
                        item = item,
                        checked = item.id == selected,
                        onClick = { onApply(item.id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun PolicyChoiceRow(
    item: PolicyChoiceItem,
    checked: Boolean,
    onClick: () -> Unit,
) {
    val p = appColors()
    val shape = RoundedCornerShape(14.dp)
    val canClick = !item.unavailable || checked
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (checked) p.accentSoft else p.field)
            .border(
                width = 1.dp,
                color = if (checked) p.accent.copy(alpha = 0.28f) else p.fieldBorder,
                shape = shape,
            )
            .clickable(enabled = canClick, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.title,
                style = TextStyle(fontSize = 12.5.sp, fontWeight = FontWeight(750), lineHeight = 16.sp),
                color = when {
                    item.unavailable -> p.red
                    checked -> p.accent
                    else -> p.ink
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = item.subtitle,
                style = TextStyle(fontSize = 10.sp, lineHeight = 14.sp),
                color = if (item.unavailable) p.red else p.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Box(
            modifier = Modifier
                .size(20.dp)
                .clip(CircleShape)
                .background(if (checked) p.accent else p.card)
                .border(
                    width = if (checked) 0.dp else 1.5.dp,
                    color = if (checked) p.accent else p.switchOff,
                    shape = CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (checked) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    modifier = Modifier.size(13.dp),
                    tint = p.card,
                )
            }
        }
    }
}

@Composable
private fun EditorErrorCard(
    message: String,
    canReload: Boolean,
    onReload: () -> Unit,
) {
    val p = appColors()
    ACard(container = p.redSoft) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.ErrorOutline,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = p.red,
                )
                Text(
                    text = message,
                    modifier = Modifier.weight(1f),
                    style = TextStyle(fontSize = 11.sp, lineHeight = 16.sp),
                    color = p.red,
                )
            }
            if (canReload) {
                ASecondaryButton(
                    text = stringResource(R.string.policy_editor_reload),
                    onClick = onReload,
                    icon = Icons.Rounded.Refresh,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun FieldHint(
    text: String,
    modifier: Modifier = Modifier,
    isError: Boolean = false,
) {
    val p = appColors()
    Text(
        text = text,
        modifier = modifier.padding(top = 6.dp),
        style = TextStyle(fontSize = 10.sp, lineHeight = 14.sp),
        color = if (isError) p.red else p.muted,
    )
}

@Composable
private fun memberChoiceItems(
    document: PolicyGroupDocument,
    draft: PolicyGroupDraft,
): List<PolicyChoiceItem> {
    val excluded = document.originalTag ?: draft.tag.trim()
    val available = document.memberOptions
        .filter { it.tag != excluded }
        .map { option ->
            PolicyChoiceItem(
                id = option.tag,
                title = option.tag,
                subtitle = memberTypeLabel(option),
            )
        }
    val availableIds = available.mapTo(mutableSetOf()) { it.id }
    val missing = draft.outbounds
        .filterNot(availableIds::contains)
        .map {
            PolicyChoiceItem(
                id = it,
                title = it,
                subtitle = stringResource(R.string.policy_editor_member_missing),
                unavailable = true,
            )
        }
    return (available + missing).distinctBy { it.id }
}

@Composable
private fun providerChoiceItems(
    document: PolicyGroupDocument,
    draft: PolicyGroupDraft,
): List<PolicyChoiceItem> {
    val visible = document.providerOptions.filter { option ->
        option.nodeCount == null || option.nodeCount > 0 || option.tag in draft.providers
    }
    val available = visible.map { option ->
        PolicyChoiceItem(
            id = option.tag,
            title = option.name.ifBlank { option.tag },
            subtitle = providerSubtitle(option),
        )
    }
    val availableIds = available.mapTo(mutableSetOf()) { it.id }
    val missing = draft.providers
        .filterNot(availableIds::contains)
        .map {
            PolicyChoiceItem(
                id = it,
                title = it,
                subtitle = stringResource(R.string.policy_editor_member_missing),
                unavailable = true,
            )
        }
    return (available + missing).distinctBy { it.id }
}

@Composable
private fun defaultMemberItems(
    document: PolicyGroupDocument,
    draft: PolicyGroupDraft,
): List<PolicyChoiceItem> {
    val known = document.memberOptions.associateBy { it.tag }
    return buildList {
        val added = mutableSetOf("")
        add(
            PolicyChoiceItem(
                id = "",
                title = stringResource(R.string.policy_group_default_auto),
                subtitle = stringResource(R.string.policy_editor_default_none_desc),
            )
        )
        draft.outbounds.distinct().forEach { tag ->
            if (!added.add(tag)) return@forEach
            val option = known[tag]
            add(
                PolicyChoiceItem(
                    id = tag,
                    title = tag,
                    subtitle = if (option != null) {
                        memberTypeLabel(option)
                    } else {
                        stringResource(R.string.policy_editor_member_missing)
                    },
                    unavailable = option == null,
                )
            )
        }
        if (draft.addAuto && added.add(AUTO_POLICY_TAG)) {
            add(
                PolicyChoiceItem(
                    id = AUTO_POLICY_TAG,
                    title = AUTO_POLICY_TAG,
                    subtitle = stringResource(R.string.policy_type_urltest_title),
                )
            )
        }
        val current = draft.defaultMember
        if (current.isNotBlank() && added.add(current)) {
            val option = known[current]
            val providerMember = draft.defaultProviderTag() != null
            add(
                PolicyChoiceItem(
                    id = current,
                    title = current,
                    subtitle = when {
                        option != null -> memberTypeLabel(option)
                        providerMember -> stringResource(R.string.policy_editor_default_provider_member)
                        else -> stringResource(R.string.policy_editor_member_missing)
                    },
                    unavailable = option == null && !(providerMember && draft.isDefaultValid()),
                )
            )
        }
    }
}

@Composable
private fun providerSubtitle(option: PolicyProviderOption): String {
    val kind = when (option.type) {
        "subscription" -> stringResource(R.string.subscriptions)
        "local" -> stringResource(R.string.node_local_config)
        else -> stringResource(R.string.policy_editor_provider_builtin)
    }
    return buildList {
        add(kind)
        option.nodeCount?.let { add(stringResource(R.string.node_count, it)) }
        if (option.name.isNotBlank() && option.name != option.tag) add(option.tag)
    }.joinToString(" · ")
}

@Composable
private fun memberTypeLabel(option: PolicyMemberOption): String = when {
    option.source == "endpoint" -> buildList {
        add(stringResource(R.string.singbox_document_endpoints))
        if (option.type.isNotBlank()) add(option.type.uppercase())
    }.joinToString(" · ")
    option.type.equals("selector", ignoreCase = true) -> stringResource(R.string.policy_type_selector_title)
    option.type.equals("urltest", ignoreCase = true) -> stringResource(R.string.policy_type_urltest_title)
    option.type.equals("loadbalance", ignoreCase = true) -> stringResource(R.string.policy_type_loadbalance_title)
    option.type.equals("direct", ignoreCase = true) -> stringResource(R.string.dashboard_mode_direct)
    option.type.equals("block", ignoreCase = true) -> stringResource(R.string.routing_block)
    option.type.isBlank() -> stringResource(R.string.policy_editor_member_missing)
    else -> option.type.uppercase()
}

@Composable
private fun policyTypeTitle(type: String): String {
    val resource = when (type) {
        "selector" -> R.string.policy_type_selector_title
        "urltest" -> R.string.policy_type_urltest_title
        "loadbalance" -> R.string.policy_type_loadbalance_title
        else -> null
    }
    return if (resource != null) stringResource(resource) else type.replaceFirstChar { it.uppercase() }
}

@Composable
private fun policyTypeDescription(type: String): String {
    val resource = when (type) {
        "selector" -> R.string.policy_type_selector_desc
        "urltest" -> R.string.policy_type_urltest_desc
        "loadbalance" -> R.string.policy_type_loadbalance_desc
        else -> null
    }
    return if (resource != null) stringResource(resource) else ""
}

private fun previewNames(names: List<String>): String =
    if (names.size <= 2) names.joinToString(" · ") else names.take(2).joinToString(" · ") + " +${names.size - 2}"
