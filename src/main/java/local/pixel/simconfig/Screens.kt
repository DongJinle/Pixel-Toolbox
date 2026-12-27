@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package local.pixel.simconfig

import net.codex.nativeclone.R

import android.os.SystemClock
import androidx.compose.animation.*
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What the status card says. */
internal data class Status(val title: String, val detail: String, val busy: Boolean = false, val alert: Boolean = false, val error: Boolean = false, val reload: Boolean = false)

private val Page get() = RoundedCornerShape(28.dp)
/** Older records carry this note; every write is manual now. */
private const val manual = " · 仅手动写入"
private val good = listOf("已符合", "已写入")
/** "已符合" only means that nothing had to change; to the user the card is written either way. */
internal fun shownState(row: SimResult) = row.state.removeSuffix(manual).let { if (it !in good) it else if (row.reloadPending) "已写入 · 重载电话服务后生效" else "已写入" }

/** Pinned bar: the title shows up only after the large one has scrolled away. Double-tap returns to the top. */
@Composable internal fun TopStrip(title: String, list: LazyListState, start: (@Composable () -> Unit)? = null, end: @Composable RowScope.() -> Unit = {}) {
    val scope = rememberCoroutineScope()
    val scrolled by remember(list) { derivedStateOf { list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > 90 } }
    val show by animateFloatAsState(if (scrolled) 1f else 0f, MaterialTheme.motionScheme.defaultSpatialSpec(), label = "title")
    val bg = MaterialTheme.colorScheme.surfaceContainer
    fun top() { if (list.canScrollBackward) scope.launch { list.animateScrollToItem(0) } }
    Box {
        Box(Modifier.matchParentSize().graphicsLayer { alpha = show.coerceIn(0f, 1f) }.background(Brush.verticalGradient(0f to bg, .8f to bg, 1f to bg.copy(alpha = 0f))))
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 20.dp).height(48.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            start?.invoke()
            Text(title, Modifier.weight(1f).padding(horizontal = 8.dp).graphicsLayer { alpha = show.coerceIn(0f, 1f); translationY = 12.dp.toPx() * (1 - show) }
                .then(if (!scrolled) Modifier.clearAndSetSemantics { } else Modifier.pointerInput(list) { detectTapGestures(onDoubleTap = { top() }) }
                    .semantics { onClick(label = "回到顶部") { top(); true } }),
                style = MaterialTheme.typography.titleLarge, maxLines = 1)
            end()
        }
    }
}

@Composable private fun BoxScope.Dock(content: @Composable RowScope.() -> Unit) {
    val bg = MaterialTheme.colorScheme.surfaceContainer
    Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Brush.verticalGradient(0f to bg.copy(alpha = 0f), .3f to bg, 1f to bg))
        .navigationBarsPadding().padding(start = 16.dp, end = 16.dp, top = 28.dp, bottom = 12.dp), content = content)
}
@Composable internal fun pagePadding() = PaddingValues(start = 16.dp, end = 16.dp,
    top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 68.dp, bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 108.dp)

@Composable private fun StatusCard(status: Status, reloadPhone: (() -> Unit)?, blob: Modifier = Modifier) {
    val c = MaterialTheme.colorScheme
    Surface(shape = Page, color = c.surfaceBright) {
        Column {
            Row(Modifier.fillMaxWidth().heightIn(min = 88.dp).padding(16.dp).semantics { liveRegion = LiveRegionMode.Polite }, verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                StatusBlob(status.busy, if (status.alert || status.error) R.drawable.ic_alert else R.drawable.ic_check,
                    when { status.error -> c.errorContainer; status.alert -> c.tertiaryContainer; else -> c.primary },
                    when { status.error -> c.onErrorContainer; status.alert -> c.onTertiaryContainer; else -> c.onPrimary }, blob)
                Column(Modifier.weight(1f)) {
                    Rolling(status.title, MaterialTheme.typography.titleLarge)
                    if (status.detail.isNotBlank()) Rolling(status.detail, MaterialTheme.typography.bodyMedium, c.onSurfaceVariant)
                }
            }
            if (reloadPhone != null) AnimatedVisibility(status.reload) {
                BigButton("重载电话服务", Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp), tonal = true, height = 48, click = reloadPhone)
            }
        }
    }
}

@Composable internal fun Home(
    back: () -> Unit, current: List<SimResult>, history: List<SimResult>, selected: Set<String>, busy: Boolean, loaded: Boolean,
    status: Status, rescan: () -> Unit, toggleAll: () -> Unit, clear: () -> Unit,
    toggle: (String) -> Unit, open: (SimResult) -> Unit, configure: () -> Unit, manage: (Action) -> Unit, reloadPhone: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    var topMenu by remember { mutableStateOf(false) }
    var pulled by remember { mutableStateOf(false) }
    val list = rememberLazyListState()
    val c = MaterialTheme.colorScheme
    // Rows rise only when a scan delivers them to the open page; otherwise the page just opens.
    var entered by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(loaded) }
    val born = remember(loaded) { if (loaded && !entered) SystemClock.uptimeMillis() else 0L }
    LaunchedEffect(loaded) { if (loaded) entered = true }
    LaunchedEffect(status.busy) { if (!status.busy) pulled = false }
    androidx.activity.compose.BackHandler(selected.isNotEmpty(), clear)
    Box(Modifier.fillMaxSize().background(c.surfaceContainer)) {
        val pull = rememberPullToRefreshState()
        val padding = pagePadding()
        PullToRefreshBox(isRefreshing = pulled, onRefresh = { if (!busy) { pulled = true; rescan() } }, state = pull, modifier = Modifier.fillMaxSize(),
            indicator = { PullToRefreshDefaults.LoadingIndicator(pull, pulled, Modifier.align(Alignment.TopCenter).statusBarsPadding()) }) {
            LazyColumn(Modifier.fillMaxSize(), list, padding) {
                item(key = "title") {
                    Text("SIM 配置", Modifier.padding(start = 8.dp, bottom = 20.dp).semantics { heading() }, style = MaterialTheme.typography.displaySmall)
                }
                item(key = "status") { StatusCard(status, reloadPhone) }
                if (!loaded) return@LazyColumn
                var order = 0
                listOf(Triple("当前 SIM", current, "暂无已确认的当前 SIM"), Triple("历史 SIM", history, "没有其他 SIM 配置")).forEach { (title, cards, empty) ->
                    val start = order
                    item(key = title) { Section(title, Modifier.rise(start, born)) }
                    if (cards.isEmpty()) item(key = "$title-empty") {
                        Segment(true, true, Modifier.rise(start + 1, born)) { Text(empty, style = MaterialTheme.typography.bodyLarge, color = c.onSurfaceVariant) }
                    }
                    itemsIndexed(cards, key = { _, row -> row.sim.id }) { i, row ->
                        SimRow(row, row.sim.id in selected, !busy, toggle, open, i == 0, i == cards.lastIndex,
                            Modifier.animateItem().padding(bottom = if (i == cards.lastIndex) 0.dp else 2.dp).rise(start + 1 + i, born))
                    }
                    order += cards.size + 1
                }
            }
        }
        TopStrip("SIM 配置", list, { RoundButton(R.drawable.ic_back, "返回", click = back) }) {
            Box {
                RoundButton(R.drawable.ic_more, "首页菜单") { topMenu = true }
                val all = selected.isNotEmpty() && selected.size == current.size + history.size
                Menu(topMenu, { topMenu = false }) {
                    Entry("重新检查", R.drawable.ic_reset, !busy) { topMenu = false; rescan() }
                    Entry("重载电话服务", R.drawable.ic_sync, !busy) { topMenu = false; reloadPhone() }
                    Entry(if (all) "取消全选" else "全选", R.drawable.ic_check, !busy && (current.isNotEmpty() || history.isNotEmpty())) { topMenu = false; toggleAll() }
                }
            }
        }
        Dock {
            BigButton(if (selected.isEmpty()) "重新检查" else "配置所选 SIM（${selected.size}）", Modifier.weight(1f), !busy, click = if (selected.isEmpty()) rescan else configure)
            AnimatedVisibility(selected.isNotEmpty(), enter = expandHorizontally(MaterialTheme.motionScheme.defaultSpatialSpec(), clip = false) + fadeIn() + scaleIn(MaterialTheme.motionScheme.defaultSpatialSpec(), .4f),
                exit = shrinkHorizontally(MaterialTheme.motionScheme.defaultSpatialSpec(), clip = false) + fadeOut() + scaleOut(targetScale = .4f)) {
                Box(Modifier.padding(start = 8.dp)) {
                    RoundButton(R.drawable.ic_more, "更多批量操作", enabled = !busy, size = 56) { menu = true }
                    Menu(menu, { menu = false }) {
                        Entry("恢复所选", R.drawable.ic_reset, (current + history).filter { it.sim.id in selected }.all { it.canRestore }) { menu = false; manage(Action.RESTORE) }
                        Entry("重置所选", R.drawable.ic_alert, danger = true) { menu = false; manage(Action.RESET) }
                    }
                }
            }
        }
    }
}

@Composable private fun Menu(open: Boolean, dismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) =
    DropdownMenu(open, dismiss, shape = RoundedCornerShape(20.dp), containerColor = MaterialTheme.colorScheme.surfaceBright, content = content)

@Composable private fun Entry(text: String, icon: Int, enabled: Boolean = true, danger: Boolean = false, click: () -> Unit) {
    val ink = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    DropdownMenuItem({ Text(text, style = MaterialTheme.typography.bodyLarge) }, click, Modifier.padding(horizontal = 4.dp).clip(RoundedCornerShape(14.dp)), enabled = enabled,
        leadingIcon = { Glyph(icon) }, colors = MenuDefaults.itemColors(textColor = ink, leadingIconColor = ink), contentPadding = PaddingValues(horizontal = 16.dp))
}

private fun mark(row: SimResult): String = row.sim.slot?.let { "${it + 1}" } ?: when (row.sim.name) {
    "中国移动" -> "移"; "中国联通" -> "联"; "中国电信" -> "电"; "中国广电" -> "广"
    else -> if (row.sim.profile == "OVERSEAS") row.sim.name.take(1) else "?"
}

@Composable private fun SimRow(row: SimResult, checked: Boolean, enabled: Boolean, toggle: (String) -> Unit, open: (SimResult) -> Unit, first: Boolean, last: Boolean, modifier: Modifier) {
    val id = row.sim.id
    val source = remember { MutableInteractionSource() }
    Box(modifier) {
        Segment(first, last, selected = checked, padding = PaddingValues(), source = source) {
            Row(Modifier.weight(1f).height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.clip(CircleShape).clickable(enabled = enabled, role = Role.Checkbox) { toggle(id) }
                    .semantics { contentDescription = "选择 ${row.sim.label}"; toggleableState = androidx.compose.ui.state.ToggleableState(checked) }
                    .padding(start = 16.dp, top = 16.dp, bottom = 16.dp, end = 8.dp)) {
                    PickBlob(mark(row), checked)
                }
                Row(Modifier.weight(1f).fillMaxHeight().combinedClickable(source, ripple(), onLongClickLabel = "选择",
                    onLongClick = { if (enabled) toggle(id) }) { open(row) }.padding(start = 8.dp, end = 16.dp, top = 14.dp, bottom = 14.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(row.sim.name, style = MaterialTheme.typography.titleMedium)
                        val ink = if (checked) LocalContentColor.current else MaterialTheme.colorScheme.onSurfaceVariant
                        listOfNotNull(place(row.sim),
                            listOf(row.sim.area, row.sim.roaming).filter { it.isNotBlank() }.joinToString(" · ").takeIf { row.sim.overseas },
                            "实验性适配".takeIf { row.sim.profile == "CBN" }).forEach {
                            Text(it, style = MaterialTheme.typography.bodyMedium, color = ink)
                        }
                        Text(shownState(row), style = MaterialTheme.typography.bodyMedium, color = if (!checked && row.state in good) MaterialTheme.colorScheme.primary else ink)
                    }
                    Glyph(R.drawable.ic_next, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
private fun place(sim: Sim) = (sim.slot?.let { "卡槽 ${it + 1} · " } ?: "") + sim.tail

@Composable internal fun Options(cards: List<SimResult>, initial: Policy, dismiss: () -> Unit, submit: (Action, Policy) -> Unit) {
    var icon4g by remember { mutableStateOf(initial.icon4g) }
    var video by remember { mutableStateOf(initial.video) }
    var warn by remember { mutableStateOf(false) }
    var modifyRegion by remember { mutableStateOf(false) }
    var region by remember { mutableStateOf<String?>(null) }
    var sent by remember { mutableStateOf(false) }
    val foreign = cards.count { it.sim.overseas }
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val type = MaterialTheme.typography
    val c = MaterialTheme.colorScheme
    // Let the sheet slide away before the work starts.
    fun send(action: Action) {
        if (sent) return
        sent = true
        val choice = Policy(icon4g, video, region.takeIf { modifyRegion })
        scope.launch { try { sheet.hide() } finally { submit(action, choice) } }
    }
    ModalBottomSheet(dismiss, sheetState = sheet, containerColor = c.surfaceContainer, shape = RoundedCornerShape(topStart = 36.dp, topEnd = 36.dp)) {
        LazyColumn(Modifier.fillMaxWidth(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 12.dp)) {
            item {
                Column(Modifier.padding(start = 8.dp, bottom = 16.dp)) {
                    Text(if (cards.size > 1) "批量配置" else "配置 ${cards.first().sim.name}", Modifier.semantics { heading() }, style = type.headlineMedium)
                    Text(if (cards.size > 1) "已选 ${cards.size} 张 SIM" else place(cards.first().sim), style = type.bodyMedium, color = c.onSurfaceVariant)
                }
            }
            if (foreign > 0) {
                item {
                    Segment(true, true, padding = PaddingValues(20.dp)) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("境外卡 · 手动适配", style = type.titleMedium)
                            Text("仅写入 5G SA / NSA 和 VoLTE 可用性。保留 APN、VoNR 和漫游开关。漫游通话需运营商支持，使用前请确认资费。", style = type.bodyMedium, color = c.onSurfaceVariant)
                            if (foreign != cards.size) Text("请分开选择内地卡与境外卡。", style = type.bodyMedium, color = c.error)
                            else if (cards.any { it.sim.base == null }) Text("请先插卡，等待系统生成配置后重新检查。", style = type.bodyMedium, color = c.error)
                        }
                    }
                }
                if (foreign == cards.size) item {
                    BigButton("为境外卡启用 5G 和 VoLTE", Modifier.fillMaxWidth().padding(top = 20.dp), !sent && cards.all { it.sim.base != null }) { send(Action.OVERSEAS) }
                }
                return@LazyColumn
            }
            item {
                Segment(true, false) {
                    Column(Modifier.weight(1f)) {
                        Text("网络能力", style = type.titleMedium)
                        Text("5G SA / NSA · VoLTE · VoNR", style = type.bodyMedium, color = c.onSurfaceVariant)
                        if (cards.any { it.sim.profile == "CBN" }) Text("中国广电为实验性适配，尚未真机验证", style = type.bodyMedium, color = c.error)
                    }
                    Dot(true)
                }
                Spacer(Modifier.height(2.dp))
                Segment(false, false, padding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 12.dp)) {
                    Column(Modifier.weight(1f)) {
                        Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("LTE 图标显示", Modifier.weight(1f), style = type.titleMedium)
                            StatusBarPreview(if (icon4g) "4G" else "LTE")
                        }
                        Connected(listOf(true to "4G", false to "LTE"), icon4g) { icon4g = it }
                    }
                }
                Spacer(Modifier.height(2.dp))
                Toggle("运营商视频通话", video, false) { if (video) video = false else warn = true }
                Spacer(Modifier.height(2.dp))
                Toggle("修改 SIM 地区代码", modifyRegion, !modifyRegion) { modifyRegion = !modifyRegion; region = null }
                AnimatedVisibility(modifyRegion, enter = expandVertically(MaterialTheme.motionScheme.defaultSpatialSpec()) + fadeIn(), exit = shrinkVertically(MaterialTheme.motionScheme.fastEffectsSpec()) + fadeOut()) {
                    Segment(false, true, Modifier.padding(top = 2.dp), padding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 12.dp)) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("修改 Android 报告的 SIM 国家代码。例如，部分 TikTok 使用限制与 SIM 地区有关。应用也可能检查 IP、账号地区等信息。", style = type.bodyMedium, color = c.onSurfaceVariant)
                            Connected(listOf("original" to "原始", "jp" to "日本", "us" to "美国", "gb" to "英国"), region) { region = it }
                        }
                    }
                }
            }
            item {
                val supported = cards.all { CarrierPolicy.supports(it.sim.profile) }
                if (!supported) Text("所选卡中有未匹配的运营商，无法完整写入。", Modifier.padding(start = 12.dp, top = 12.dp), style = type.bodyMedium, color = c.error)
                BigButton("写入所选", Modifier.fillMaxWidth().padding(top = 20.dp), !sent && (!modifyRegion || region != null) && supported) { send(Action.FULL) }
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BigButton("仅改图标", Modifier.weight(1f), !sent, tonal = true) { send(Action.ICON) }
                    BigButton("仅应用地区", Modifier.weight(1f), !sent && modifyRegion && region != null, tonal = true) { send(Action.REGION) }
                }
            }
        }
    }
    if (warn) Ask(R.drawable.ic_call, "开启运营商视频通话？",
        "部分 Pixel 开启后拨打某些号码可能在响铃前挂断，因此默认关闭。如遇到问题，请关闭 SIM 设置里的运营商视频通话，并检查电话应用「通话账号」里的视频通话开关。",
        "仍然开启", "保持关闭", dismiss = { warn = false }) { warn = false; video = true }
}

@Composable internal fun Toggle(title: String, on: Boolean, last: Boolean, first: Boolean = false, note: String? = null, enabled: Boolean = true, click: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    Segment(first, last, Modifier.semantics { toggleableState = androidx.compose.ui.state.ToggleableState(on) }, enabled = enabled, role = Role.Switch, click = click, source = source) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (note != null) Text(note, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(on, null, enabled = enabled, thumbContent = { if (on) Glyph(R.drawable.ic_check, Modifier.size(SwitchDefaults.IconSize)) }, interactionSource = source)
    }
}

@Composable internal fun Dot(on: Boolean) {
    val c = MaterialTheme.colorScheme
    Box(Modifier.size(32.dp).background(if (on) c.primaryContainer else c.surfaceContainerHighest, CircleShape), Alignment.Center) {
        Glyph(if (on) R.drawable.ic_check else R.drawable.ic_off, Modifier.size(18.dp), if (on) c.onPrimaryContainer else c.onSurfaceVariant)
    }
}

@Composable private fun Cell(name: String, value: String, on: Boolean, shape: RoundedCornerShape, modifier: Modifier) =
    Row(modifier.fillMaxHeight().background(MaterialTheme.colorScheme.surfaceBright, shape).padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Dot(on)
        Column {
            Text(name, style = MaterialTheme.typography.titleMedium)
            Text(value, style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }

@Composable private fun Expander(title: String, open: Boolean, last: Boolean, click: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val turn by animateFloatAsState(if (open) 90f else 0f, MaterialTheme.motionScheme.defaultSpatialSpec(), label = "chevron")
    Column {
        Segment(false, last && !open, Modifier.semantics { stateDescription = if (open) "已展开" else "已收起" }, click = click) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            Glyph(R.drawable.ic_next, Modifier.graphicsLayer { rotationZ = turn }, MaterialTheme.colorScheme.onSurfaceVariant)
        }
        AnimatedVisibility(open, enter = expandVertically(MaterialTheme.motionScheme.defaultSpatialSpec()) + fadeIn(), exit = shrinkVertically(MaterialTheme.motionScheme.fastEffectsSpec()) + fadeOut()) {
            Segment(false, last, Modifier.padding(top = 2.dp), padding = PaddingValues(horizontal = 20.dp, vertical = 16.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
            }
        }
    }
}
@Composable private fun Pair2(name: String, value: String) = Column {
    Text(name, style = MaterialTheme.typography.bodyMedium)
    Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable internal fun Detail(row: SimResult, work: Status?, busy: Boolean, back: () -> Unit, requestPhone: () -> Unit,
    configure: () -> Unit, manage: (Action) -> Unit, reloadPhone: () -> Unit) {
    var fields by remember { mutableStateOf(false) }
    var showLive by remember(row.sim.id) { mutableStateOf(false) }
    val list = rememberLazyListState()
    var effective by remember(row) { mutableStateOf(row.live) }
    val context = LocalContext.current
    var status by remember(row) { mutableStateOf(row.liveStatus ?: "尚未读取系统生效值") }
    val scope = rememberCoroutineScope()
    fun readLive() {
        if (context.checkSelfPermission(android.Manifest.permission.READ_PHONE_STATE) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPhone()
            status = "授权电话权限后再点一次读取"
            return
        }
        status = "正在读取系统配置…"
        scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { readSystemValues(context, row.sim, engineCardsForRead(context)) } }
            effective = result.getOrNull()
            status = result.fold({ "已读取此卡槽的系统生效值" }, { it.message ?: "系统配置无法读取" })
        }
    }
    val sim = row.sim
    val type = MaterialTheme.typography
    val c = MaterialTheme.colorScheme
    fun summaryValue(key: String) = if (row.fields.isEmpty()) effective?.get(key) else row.fields[key]?.first
    val missing = when {
        row.fields.isNotEmpty() || effective != null -> "未配置"
        status == "正在读取系统配置…" -> "读取中…"
        sim.slot == null -> "无保存记录"
        status == "系统配置尚未就绪" -> "待系统生成"
        else -> "—"
    }
    val nr = summaryValue(ConfigPatch.NR)?.trim('[', ']')?.split(',')?.map { it.trim() }
    val card = work ?: shownState(row).split(" · ", limit = 2).let { part ->
        val failed = part[0] == "失败" || part[0] == "配置读取失败"
        Status(part[0], when {
            row.reloadPending && !failed -> "已保存，重载电话服务后生效"
            part.size > 1 -> part[1]
            sim.slot != null -> "卡槽内的 SIM"
            else -> "历史 SIM，显示最后保存的配置"
        }, alert = row.reloadPending || row.state !in good, error = failed)
    }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), list, pagePadding()) {
            item {
                Column(Modifier.padding(start = 8.dp, bottom = 20.dp)) {
                    Text(sim.name, Modifier.semantics { heading() }, style = type.displaySmall)
                    Text(place(sim), style = type.bodyMedium, color = c.onSurfaceVariant)
                }
            }
            item { StatusCard(card, null) }
            item {
                Column {
                    Section("网络与通话")
                    fun flag(key: String) = summaryValue(key).let { v -> Triple(if (v == "true") "已配置" else if (v == "false") "关闭" else v ?: missing, v == "true", v) }
                    val volte = flag(ConfigPatch.VOLTE); val vonr = flag("vonr_enabled_bool"); val video = flag(CarrierPolicy.VIDEO); val icon = flag(CarrierPolicy.SHOW_4G)
                    val cells = listOf(
                        Triple("5G SA", nr?.let { if ("2" in it) "已配置" else "未配置" } ?: missing, nr?.contains("2") == true),
                        Triple("5G NSA", nr?.let { if ("1" in it) "已配置" else "未配置" } ?: missing, nr?.contains("1") == true),
                        Triple("VoLTE", volte.first, volte.second), Triple("VoNR", vonr.first, vonr.second),
                        Triple("LTE 图标", when (icon.third) { "true" -> "显示为 4G"; "false" -> "显示为 LTE"; else -> icon.first }, icon.third != null),
                        Triple("视频通话", if (video.second) "开启" else video.first, video.second))
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        cells.chunked(2).forEachIndexed { r, pair ->
                            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                pair.forEachIndexed { i, (name, value, on) ->
                                    fun k(hit: Boolean) = if (hit) 28.dp else 4.dp
                                    Cell(name, value, on, RoundedCornerShape(k(r == 0 && i == 0), k(r == 0 && i == 1), k(r == 2 && i == 1), k(r == 2 && i == 0)), Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }
            item {
                Column {
                    Section("归属与漫游")
                    val lines = buildList {
                        add("归属地区" to sim.area); add("归属网编号" to sim.home.ifBlank { "未知" })
                        if (sim.slot != null && sim.network.isNotBlank()) { add("当前网络" to sim.network); add("漫游状态" to sim.roaming); add("数据漫游开关" to sim.dataRoaming) }
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) { lines.forEachIndexed { i, (a, b) -> Line(a, b, i == 0, i == lines.lastIndex) } }
                    val note = when {
                        sim.slot == null -> "历史卡未插入，无法查询当前网络。"
                        sim.network.isBlank() -> "请确认电话权限并重新检查。"
                        else -> "漫游通话取决于套餐和接入网络。"
                    } + if (sim.profile == "CBN") "广电适配尚未真机验证。" else ""
                    Text(note, Modifier.padding(start = 20.dp, top = 12.dp), style = type.bodySmall, color = c.onSurfaceVariant)
                }
            }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Section("配置信息")
                    val region = summaryValue(ConfigPatch.COUNTRY)?.takeIf { it.isNotBlank() }?.uppercase()
                    Line("SIM 地区", region ?: if (row.fields.isEmpty() && effective == null) missing else "原始地区", first = true)
                    Line("手机号尾号", sim.phoneTail ?: "还没读到，VoLTE 注册后会显示")
                    Line(if (sim.id.length < 15) "卡号开头" else "卡号（ICCID）尾号", if (sim.id.length < 15) sim.id else sim.id.takeLast(4))
                    if (sim.shared) Segment(false, false) {
                        Text("系统只按“${sim.fileIccid}”查找这张卡的配置（完整卡号带字母）。卡号开头相同的卡会共用这一份。", style = type.bodyMedium, color = c.onSurfaceVariant)
                    }
                    Line("运营商编号", if (sim.fileId == sim.carrier) sim.carrier else "${sim.carrier} · 细分 ${sim.fileId}")
                    if (row.fields.isEmpty() || row.savedSource != null || row.state.contains("已重置")) {
                        Line("配置来源", row.savedSource ?: when {
                            row.fields.isNotEmpty() -> "本地配置文件"
                            effective != null -> "系统生效值"
                            else -> "暂无本地缓存"
                        })
                        if (row.state.contains("已重置")) Line("本工具写入", "未配置")
                    }
                    Expander("查看配置字段", fields, sim.slot == null, { fields = !fields }) {
                        val shown = if (row.fields.isNotEmpty()) row.fields.toList() else effective.orEmpty().map { it.key to (it.value to null) }
                        if (shown.isEmpty()) Text("暂无字段", style = type.bodyMedium, color = c.onSurfaceVariant)
                        shown.forEach { (key, v) -> Pair2(key, (if (row.fields.isEmpty()) "系统：" else "保存：") + (v.first ?: "无") + (v.second?.let { "\n目标：$it" } ?: "")) }
                    }
                    if (sim.slot != null) Expander("系统生效值", showLive, true, { showLive = !showLive }) {
                        Text(status, style = type.bodyMedium, color = c.onSurfaceVariant)
                        effective?.let { values -> liveFields.forEach { (title, key) -> Pair2(title, values[key] ?: "未配置") } }
                        BigButton("重新读取", Modifier.fillMaxWidth(), status != "正在读取系统配置…", tonal = true, height = 48, click = ::readLive)
                    }
                }
            }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Section("维护")
                    @Composable fun act(icon: Int, text: String, first: Boolean, last: Boolean, on: Boolean, danger: Boolean = false, click: () -> Unit) =
                        Segment(first, last, enabled = on, role = Role.Button, click = click) {
                            val ink = if (danger) c.error else c.onSurface
                            Glyph(icon, tint = ink); Text(text, style = type.bodyLarge, color = ink)
                        }
                    act(R.drawable.ic_sync, "重载电话服务", true, false, !busy, click = reloadPhone)
                    act(R.drawable.ic_reset, "恢复写入前配置", false, false, !busy && row.canRestore) { manage(Action.RESTORE) }
                    act(R.drawable.ic_alert, "重置此卡配置", false, true, !busy, true) { manage(Action.RESET) }
                }
            }
        }
        TopStrip(sim.name, list, start = { RoundButton(R.drawable.ic_back, "返回", click = back) })
        Dock { BigButton("配置此卡", Modifier.weight(1f), !busy, click = configure) }
    }
}
