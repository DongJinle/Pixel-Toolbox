@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package local.pixel.simconfig

import net.codex.nativeclone.R
import net.codex.nativeclone.Tools

import android.content.Context
import android.telephony.CarrierConfigManager
import android.telephony.SubscriptionManager
import androidx.compose.runtime.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** State shared by the pages. Every page is its own activity, so that the system draws one and the same back animation for all of them. */
internal class Model private constructor(private val context: Context) {
    companion object {
        private var one: Model? = null
        /** Main thread only. */
        fun get(context: Context) = one ?: Model(context.applicationContext).also { one = it }
    }
    val engine = CarrierEngine(context)
    private val scope = MainScope()
    private val looks = context.getSharedPreferences("appearance", Context.MODE_PRIVATE)
    var theme by mutableIntStateOf(looks.getInt("theme", 0).coerceIn(0, 2)); private set
    val tools = Tools(context, scope)
    private var visible = 0
    private var queued = false
    private var settle: Job? = null
    private val receiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: android.content.Intent) {
            settle?.cancel()
            settle = scope.launch { delay(400); if (visible > 0) refresh() }
        }
    }
    var rows by mutableStateOf(listOf<SimResult>())
    var selected by mutableStateOf(setOf<String>())
    var detail by mutableStateOf<SimResult?>(null)
    var message by mutableStateOf("正在检查 SIM 配置…")
    var busy by mutableStateOf(false)
    var scanning by mutableStateOf(false)
    var loaded by mutableStateOf(false)
    var reloadStatus by mutableStateOf<String?>(null)
    var pendingReload by mutableStateOf(setOf<String>())
    var lastInventory by mutableStateOf<Pair<List<Sim>, Boolean>?>(null)
    var lastStamp by mutableStateOf<String?>(null)
    var lastPhonePermission by mutableStateOf<Boolean?>(null)
    /** Values the system uses right now, readable without root. Null until the phone permission is granted. */
    var bare by mutableStateOf<List<Bare>?>(null); private set
    private var afterPhone: ((Boolean) -> Unit)? = null
    private fun hasPhone() = context.checkSelfPermission(android.Manifest.permission.READ_PHONE_STATE) == android.content.pm.PackageManager.PERMISSION_GRANTED
    /** Runs [then] once the phone permission has been answered, so that nothing has to be tapped twice. */
    fun withPhone(request: () -> Unit, then: (Boolean) -> Unit) { if (hasPhone()) then(true) else { afterPhone = then; request() } }
    fun phoneAnswered(granted: Boolean) {
        val then = afterPhone ?: return
        afterPhone = null
        scope.launch { while (busy) delay(50); then(granted) }
    }
    fun readBare() {
        if (!hasPhone()) { bare = null; return }
        scope.launch { bare = withContext(Dispatchers.IO) { runCatching { readWithoutRoot(context) }.getOrDefault(emptyList()) } }
    }
    fun scan(force: Boolean = true, retryMissingCache: Boolean = true) {
        if (busy || !tools.root) return // Root is only used after the user has asked for it.
        busy = true
        if (force || !loaded) {
            scanning = true
            message = "正在检查 SIM 配置…"
        }
        scope.launch {
            try {
                val (inventory, stamp) = withContext(Dispatchers.IO) {
                    if (!loaded) engine.identify()
                    engine.cards() to engine.configStamp()
                }
                val phonePermission = context.checkSelfPermission(android.Manifest.permission.READ_PHONE_STATE) ==
                    android.content.pm.PackageManager.PERMISSION_GRANTED
                if (!force && loaded && inventory == lastInventory && stamp == lastStamp &&
                    phonePermission == lastPhonePermission) return@launch
                scanning = true
                message = "正在检查 SIM 配置…"
                android.util.Log.i("PixelSimConfig", "SIM scan started")
                val (result, settledStamp) = withContext(Dispatchers.IO) {
                    val checked = inventory.first.map { sim ->
                        val row = try {
                            engine.inspect(sim) // Read only. Writing always needs an explicit choice.
                        } catch (e: Exception) {
                            android.util.Log.w("PixelSimConfig", "读取 SIM 配置失败", e)
                            SimResult(sim, "配置读取失败")
                        }
                        preloadSystem(context, row, inventory).copy(
                            reloadPending = row.reloadPending || row.sim.id in pendingReload
                        ).verified().also { result ->
                            if (result.savedSource != "上次读取记录") runCatching { engine.rememberRead(result) }
                        }
                    }
                    checked to stamp
                }
                lastInventory = inventory
                lastStamp = settledStamp
                lastPhonePermission = phonePermission
                rows = result
                pendingReload = pendingReload + result.filter { it.reloadPending }.map { it.sim.id }
                detail = detail?.let { old -> result.firstOrNull { it.sim.id.equals(old.sim.id, true) } ?: old }
                loaded = true
                selected = selected.intersect(rows.map { it.sim.id }.toSet())
                message = if (inventory.second) "Root 已授权 · 检查完成" else "Root 已授权 · 当前卡槽未能核实"
                if (retryMissingCache && result.any { engine.needsAutomaticCache(it.sim) }) {
                    scope.launch {
                        delay(1600)
                        if (!busy && visible > 0 &&
                            rows.any { engine.needsAutomaticCache(it.sim) }) scan(force = false, retryMissingCache = false)
                    }
                }
            } catch (e: Exception) {
                message = e.message ?: "无法读取 SIM 配置"
                android.util.Log.w("PixelSimConfig", message)
            }
            finally { scanning = false; idle() }
        }
    }
    fun operate(targets: List<SimResult>, action: Action, policy: Policy? = null) {
        if (busy || targets.isEmpty()) return
        busy = true
        message = "正在处理 ${targets.size} 张 SIM…"
        scope.launch {
            try {
                val updates = withContext(Dispatchers.IO) {
                    val writes = action in listOf(Action.FULL, Action.OVERSEAS, Action.ICON, Action.REGION)
                    // Read again: the permission may have just been granted, and only then is the file name certain.
                    val now = if (writes) runCatching { engine.cards() } else null
                    targets.map { row ->
                        try {
                            val sim = if (writes) {
                                val (cards, identified) = now!!.getOrThrow()
                                val fresh = cards.firstOrNull { it.id.equals(row.sim.id, true) }
                                    ?: error("未找到此卡，请重新检查")
                                check(fresh.base != null || (identified && fresh.slot != null)) {
                                    "暂无本地缓存，请插入这张 SIM 后再手动写入"
                                }
                                fresh
                            } else row.sim
                            engine.apply(sim, action, policy ?: engine.stored(sim))
                        }
                        catch (e: Exception) { row.copy(state = "失败 · ${e.message ?: "无法操作"}") }
                    }
                    }.let { changed ->
                        val inventory = runCatching { engine.cards() }.getOrNull()
                        changed.map {
                            preloadSystem(context, it, inventory).verified().also { result ->
                                if (result.savedSource != "上次读取记录") runCatching { engine.rememberRead(result) }
                            }
                        }
                    }.associateBy { it.sim.id }
                rows = rows.map { updates[it.sim.id] ?: it }
                detail = detail?.let { updates[it.sim.id] ?: it }
                pendingReload = pendingReload + updates.values.filter { it.reloadPending }.map { it.sim.id }
                val failureCount = updates.values.count { it.state.startsWith("失败") }
                message = when {
                    failureCount != 0 -> "处理结束 · $failureCount 张失败"
                    updates.values.any { it.reloadPending } -> "已保存 · 待重新加载"
                    else -> "处理结束 · ${updates.size} 张 SIM"
                }
            } finally { idle() }
        }
    }
    fun reloadPhone(requestPhone: () -> Unit) {
        if (busy) return
        if (!hasPhone()) return withPhone(requestPhone) {
            if (it) reloadPhone(requestPhone) else reloadStatus = "没有电话权限，无法确认是否正在通话，所以没有重载。可以在系统设置里允许后再试。"
        }
        busy = true
        reloadStatus = "正在重载电话服务…"
        scope.launch {
            val result = try {
                withContext(Dispatchers.IO) {
                    val oldPid = engine.restartPhoneService()
                    var restarted = false
                    repeat(12) {
                        if (!restarted) {
                            delay(500)
                            restarted = engine.phoneServiceRestarted(oldPid)
                        }
                    }
                    check(restarted) { "尚未确认电话服务重新启动，请等待网络恢复后重新检查" }
                }
                true
            } catch (e: Exception) {
                reloadStatus = e.message ?: "电话服务重载失败"
                false
            } finally { idle() }
            if (result) {
                pendingReload = emptySet()
                rows = rows.map { it.copy(reloadPending = false) }
                detail = detail?.copy(reloadPending = false)
                reloadStatus = "电话服务已重启。等网络恢复后，可在「系统生效值」核对。"
                scan()
                // The phone number arrives with the VoLTE registration, some seconds after the service is back.
                delay(9000)
                if (visible > 0) refresh()
            }
        }
    }
    fun switchTheme() { theme = (theme + 1) % 3; looks.edit().putInt("theme", theme).apply() }
    fun start() {
        if (visible++ > 0) return
        androidx.core.content.ContextCompat.registerReceiver(context, receiver, android.content.IntentFilter().apply {
            addAction("android.intent.action.SIM_STATE_CHANGED")
            addAction("android.telephony.action.SIM_CARD_STATE_CHANGED")
            addAction("android.telephony.action.SIM_APPLICATION_STATE_CHANGED")
            addAction(CarrierConfigManager.ACTION_CARRIER_CONFIG_CHANGED)
        }, androidx.core.content.ContextCompat.RECEIVER_EXPORTED)
    }
    fun stop() { if (--visible == 0) { context.unregisterReceiver(receiver); settle?.cancel(); queued = false } }
    fun resume() { tools.poll(); refresh() }
    private fun refresh() { if (!tools.root) readBare() else if (busy) queued = true else scan(force = !loaded) }
    /** Ends a job and runs the check that was asked for meanwhile. */
    private fun idle() {
        busy = false
        if (queued) scope.launch { if (queued && !busy && visible > 0) { queued = false; scan(force = !loaded) } }
    }
    val current get() = rows.filter { it.sim.slot != null }
    val history get() = rows.filter { it.sim.slot == null }
    val targets get() = rows.filter { it.sim.id in selected }
    val reloading get() = reloadStatus == "正在重载电话服务…"
    val processing get() = busy && message.startsWith("正在处理")
    // A quiet check on resume must not make the buttons blink.
    val shownBusy get() = scanning || processing || reloading || (!loaded && busy)
    val work: Status? get() = when {
        reloading -> Status("正在重载", "正在重启电话服务", busy = true)
        processing -> Status(message.removeSuffix("…"), "请稍候", busy = true)
        scanning || (!loaded && busy) -> Status("正在检查", "正在读取 SIM 配置", busy = true)
        else -> null
    }
    val status: Status get() = work ?: run {
        val parts = message.split(" · ", limit = 2)
        when {
            message.contains("张失败") -> Status(parts[0], parts.getOrElse(1) { "" }, error = true)
            parts[0] == "Root 已授权" || parts[0] == "处理结束" || parts[0] == "已保存" ->
                if (pendingReload.isNotEmpty() || rows.any { it.reloadPending }) Status("已保存", "重载电话服务后生效", alert = true, reload = true)
                else if (parts[0] == "Root 已授权") Status(parts.getOrElse(1) { "检查完成" }, rows.count { it.state == "未写入" }.let { if (it == 0) parts[0] else "$it 张 SIM 未写入，选中后可配置" }, alert = parts.getOrNull(1) != "检查完成")
                else Status(parts[0], parts.getOrElse(1) { "" })
            else -> Status(if (loaded) "操作未完成" else "无法读取", message, error = true)
        }
    }
}

/** Dialogs of a page. Only the page in front shows the shared ones. */
@Composable internal fun Dialogs(m: Model, front: Boolean, requestPhone: () -> Unit, asks: Asks) {
    val tools = m.tools
    if (front && tools.denied) Ask(R.drawable.ic_alert, "需要 Root 授权", "请在 Root 管理器中允许“Pixel 工具箱”，然后重新检查。\n\n只有 SIM 配置和应用双开会用到，底部沉浸不需要。", "重新检查", "暂不", dismiss = { tools.denied = false }) { tools.authorize() }
    if (asks.reload) Ask(R.drawable.ic_sync, "重载电话服务？", "手机不会整机重启。所有 SIM 可能短暂掉网，电话服务恢复后会重新读取配置。通话中无法执行。",
        "重载", dismiss = { asks.reload = false }) { asks.reload = false; m.reloadPhone(requestPhone) }
    m.reloadStatus?.let { text ->
        if (front && !m.reloading) Ask(if (text.startsWith("电话服务已重启")) R.drawable.ic_check else R.drawable.ic_alert, "电话服务", text, "知道了", null,
            dismiss = { m.reloadStatus = null }) { m.reloadStatus = null }
    }
    asks.sheet?.let { cards ->
        val policies = remember(cards) { cards.map { m.engine.stored(it.sim) } }
        val initial = policies.distinct().singleOrNull() ?: Policy()
        Options(cards, initial, dismiss = { asks.sheet = null }, submit = { action, options -> asks.sheet = null; m.withPhone(requestPhone) { m.operate(cards, action, options) } })
    }
    asks.confirm?.let { (action, cards) ->
        val reset = action == Action.RESET
        Ask(if (reset) R.drawable.ic_alert else R.drawable.ic_reset, if (reset) "重置 SIM 配置？" else "恢复写入前配置？",
            (if (reset) "删除所选卡的 CarrierConfig 缓存及覆盖。系统再次识别卡时会重新生成。APN 等独立设置由系统管理。"
            else "还原本工具最近一次写入前的配置。") + (if (cards.any { it.sim.shared }) "\n\n卡号带字母的卡会和卡号开头相同的卡共用配置，它们也会受影响。" else "") + "\n\n" + cards.joinToString("\n") { it.sim.label },
            if (reset) "确认重置" else "确认恢复", danger = reset, dismiss = { asks.confirm = null }) { asks.confirm = null; m.operate(cards, action) }
    }
}

/** Questions raised by one page. */
internal class Asks {
    var reload by mutableStateOf(false)
    var sheet by mutableStateOf<List<SimResult>?>(null)
    var confirm by mutableStateOf<Pair<Action, List<SimResult>>?>(null)
}

@Composable internal fun SimPage(m: Model, asks: Asks, back: () -> Unit, open: () -> Unit) =
    Home(back, m.current, m.history, m.selected, m.shownBusy, m.loaded, m.status, { m.scan() },
        toggleAll = { m.selected = if (m.selected.size == m.rows.size) emptySet() else m.rows.map { it.sim.id }.toSet() },
        clear = { m.selected = emptySet() },
        toggle = { id -> m.selected = if (id in m.selected) m.selected - id else m.selected + id },
        open = { m.detail = it; open() },
        configure = { asks.sheet = m.targets },
        manage = { asks.confirm = it to m.targets }, reloadPhone = { asks.reload = true })

@Composable internal fun DetailPage(m: Model, asks: Asks, back: () -> Unit, requestPhone: () -> Unit) {
    val row = m.detail ?: return
    Detail(row, m.work, m.shownBusy, back, requestPhone, configure = { asks.sheet = listOf(row) },
        manage = { asks.confirm = it to listOf(row) }, reloadPhone = { asks.reload = true })
}

internal val liveFields = listOf(
    "5G SA / NSA" to ConfigPatch.NR, "VoLTE" to ConfigPatch.VOLTE, "VoNR" to "vonr_enabled_bool",
    "5G+ 显示规则" to ConfigPatch.ICON, "LTE 图标" to "show_4g_for_lte_data_icon_bool",
    "运营商视频通话" to "carrier_vt_available_bool", "SIM 地区代码" to ConfigPatch.COUNTRY)

private fun preloadSystem(context: android.content.Context, row: SimResult, inventory: Pair<List<Sim>, Boolean>?): SimResult {
    if (row.sim.slot == null) return row
    if (context.checkSelfPermission(android.Manifest.permission.READ_PHONE_STATE) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
        return row.copy(live = null, liveStatus = "授权电话权限后可读取系统生效值")
    }
    return runCatching { readSystemValues(context, row.sim, inventory) }.fold(
        { row.copy(live = it, liveStatus = "已读取此卡槽的系统生效值") },
        { row.copy(live = null, liveStatus = it.message ?: "系统配置无法读取") }
    )
}

private fun SimResult.verified() =
    if (!reloadPending && CarrierPolicy.notApplied(state, live?.get(ConfigPatch.VOLTE)))
        copy(state = "未生效 · 文件已写入，系统还没采用；重载电话服务或重启后再检查") else this

internal fun readSystemValues(context: android.content.Context, sim: Sim, inventory: Pair<List<Sim>, Boolean>?): Map<String, String> {
    val slot = checkNotNull(sim.slot)
    val sm = context.getSystemService(SubscriptionManager::class.java)
    val sub = sm.activeSubscriptionInfoList.orEmpty().singleOrNull { it.simSlotIndex == slot }
        ?: error("卡槽内的 SIM 已变化，请重新检查")
    val active = sub.iccId.orEmpty()
    val verified = inventory?.second == true && inventory.first.any { it.slot == slot && it.id.equals(sim.id, true) }
    check(if (active.isNotEmpty()) active.equals(sim.id, true) else verified) { "无法核实卡槽内的 SIM，请重新检查" }
    val cm = context.getSystemService(CarrierConfigManager::class.java)
    val values = liveValues(cm, sub.subscriptionId)
    check(sm.activeSubscriptionInfoList.orEmpty().any { it.simSlotIndex == slot && it.subscriptionId == sub.subscriptionId }) {
        "卡槽内的 SIM 已变化，请重新检查"
    }
    return values
}

private fun liveValues(cm: CarrierConfigManager, subId: Int): Map<String, String> {
    @Suppress("DEPRECATION")
    val bundle = if (android.os.Build.VERSION.SDK_INT >= 34) cm.getConfigForSubId(subId, *liveFields.map { it.second }.toTypedArray())
        else cm.getConfigForSubId(subId)
    check(bundle != null && CarrierConfigManager.isConfigForIdentifiedCarrier(bundle)) { "系统配置尚未就绪" }
    return liveFields.mapNotNull { (_, key) ->
        @Suppress("DEPRECATION") val value = bundle.get(key)
        value?.let { key to if (it is IntArray) it.contentToString() else it.toString() }
    }.toMap()
}

internal class Bare(val name: String, val text: String)
private fun readWithoutRoot(context: Context): List<Bare> {
    val cm = context.getSystemService(CarrierConfigManager::class.java)
    return context.getSystemService(SubscriptionManager::class.java).activeSubscriptionInfoList.orEmpty().sortedBy { it.simSlotIndex }.map { sub ->
        val text = runCatching { liveValues(cm, sub.subscriptionId) }.fold({ v ->
            fun on(key: String) = if (v[key] == "true") "已开" else "未开"
            "VoLTE ${on(ConfigPatch.VOLTE)} · Vo5G ${on("vonr_enabled_bool")} · SIM 地区 ${v[ConfigPatch.COUNTRY]?.takeIf { it.isNotBlank() }?.uppercase() ?: "原始"}"
        }, { it.message ?: "无法读取" })
        Bare("卡槽 ${sub.simSlotIndex + 1} · ${sub.carrierName ?: "SIM"}", text)
    }
}

internal fun engineCardsForRead(context: android.content.Context) =
    CarrierEngine(context.applicationContext).let { engine -> engine.identify(); engine.cards() }

