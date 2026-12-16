@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package net.codex.nativeclone

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import local.pixel.simconfig.*
import net.codex.pixel.edgedual.Keys

internal class CloneApp(val pkg: String, val name: String, val icon: ImageBitmap)

/** Live state of the tools shown on the first page. */
internal class Tools(private val ctx: Context, private val scope: CoroutineScope) {
    private val prefs = ctx.getSharedPreferences("toolbox", Context.MODE_PRIVATE)
    var live by mutableStateOf<Boolean?>(null); private set
    var mode by mutableIntStateOf(Client.mode(ctx)); private set
    var exceptions by mutableIntStateOf(0); private set
    /** True once the user has granted root from inside the app; nothing calls su before that. */
    var root by mutableStateOf(prefs.getBoolean("root", false)); private set
    var checking by mutableStateOf(false); private set
    var denied by mutableStateOf(false)
    var clones by mutableStateOf<List<CloneApp>?>(null); private set
    var cloneId = -1; private set

    fun poll() { edge(Intent()); if (root) load(false) }
    fun edge(change: Intent) = Client.send(ctx, change) { code, _ ->
        live = code == 1
        mode = Client.mode(ctx).coerceIn(0, 2)
        exceptions = if (mode == Keys.OFF) 0 else Client.exceptions(ctx, mode).size
    }
    fun authorize() { denied = false; load(true) }
    private fun load(asked: Boolean) {
        if (checking) return
        checking = true
        scope.launch {
            val ok = withContext(Dispatchers.IO) { runCatching { CloneBackend.verifyRoot() }.isSuccess }
            if (ok != root) { root = ok; prefs.edit().putBoolean("root", ok).apply() }
            if (!ok) { denied = asked; checking = false; return@launch }
            withContext(Dispatchers.IO) {
                runCatching {
                    val id = CloneBackend.findCloneUserId(ctx)
                    val known = clones.orEmpty().associateBy { it.pkg }
                    val start = CloneBackend.queryLaunchableComponents(id)
                    val pm = ctx.packageManager
                    id to CloneBackend.listClonePackages(id).filter { it in start && it != ctx.packageName }.mapNotNull { pkg ->
                        val info = runCatching { pm.getApplicationInfo(pkg, 0) }.getOrNull()?.takeIf { !CloneBackend.isSystemApp(it) } ?: return@mapNotNull null
                        known[pkg] ?: CloneApp(pkg, info.loadLabel(pm).toString(), info.loadIcon(pm).toBitmap(144, 144).asImageBitmap())
                    }.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
                }
            }.onSuccess { cloneId = it.first; clones = it.second }.onFailure { android.util.Log.w("PixelToolbox", "clone list", it); if (clones == null) clones = emptyList() }
            checking = false
        }
    }
}

private val round = RoundedCornerShape(28.dp)

@Composable private fun Mark(icon: Int) = MaterialTheme.colorScheme.let { c ->
    Box(Modifier.size(48.dp).background(c.secondaryContainer, CircleShape), Alignment.Center) { Glyph(icon, tint = c.onSecondaryContainer) }
}
@Composable private fun RowScope.Words(title: String, text: String, large: Boolean = false) = Column(Modifier.weight(1f)) {
    Text(title, style = if (large) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp))
    if (text.isNotEmpty()) Rolling(text, MaterialTheme.typography.bodyMedium, MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable private fun Tool(icon: Int, title: String, text: String, open: (() -> Unit)?, content: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.padding(top = 12.dp), round, MaterialTheme.colorScheme.surfaceBright) {
        Column {
            Row((if (open == null) Modifier else Modifier.clickable(onClick = open)).fillMaxWidth().heightIn(min = 80.dp).padding(start = 16.dp, end = 20.dp, top = 16.dp, bottom = 16.dp),
                Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
                Mark(icon)
                Words(title, text)
                if (open != null) Glyph(R.drawable.ic_next, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            content()
        }
    }
}
@Composable private fun NeedRoot(text: String, tools: Tools) = Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, bottom = 16.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
    Text(text, Modifier.weight(1f), MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
    BigButton(if (tools.checking) "检查中" else "去授权", Modifier.width(96.dp), !tools.checking, height = 44) { tools.authorize() }
}

@Composable internal fun Hub(tools: Tools, sims: List<SimResult>, sim: Status, loaded: Boolean, pending: Boolean, theme: Int, switchTheme: () -> Unit,
    openSim: () -> Unit, openStatus: () -> Unit) {
    val ctx = LocalContext.current
    val c = MaterialTheme.colorScheme
    val list = rememberLazyListState()
    val live = tools.live != false
    Box(Modifier.fillMaxSize().background(c.surfaceContainer)) {
        val pad = pagePadding()
        LazyColumn(Modifier.fillMaxSize(), list, PaddingValues(start = 16.dp, end = 16.dp, top = pad.calculateTopPadding(), bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 16.dp)) {
            item { Text("Pixel 工具箱", Modifier.padding(start = 8.dp, bottom = 20.dp).semantics { heading() }, style = MaterialTheme.typography.displaySmall) }
            item {
                val ok = live && tools.root
                Surface(openStatus, shape = round, color = c.surfaceBright) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 88.dp).padding(start = 16.dp, end = 20.dp, top = 16.dp, bottom = 16.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
                        StatusBlob(tools.live == null, if (ok) R.drawable.ic_check else R.drawable.ic_alert, if (ok) c.primary else c.tertiaryContainer, if (ok) c.onPrimary else c.onTertiaryContainer)
                        Words(if (ok) "全部就绪" else if (live) "未授权 Root" else "模块未生效",
                            if (ok) "LSP 已生效 · Root 已授权" else if (live) "底部沉浸可以正常使用" else if (tools.root) "底部沉浸暂不可用，其他功能正常" else "Root 也未授权", true)
                        Glyph(R.drawable.ic_next, tint = c.onSurfaceVariant)
                    }
                }
            }
            item {
                val text = when {
                    !tools.root -> "需要 Root 授权"
                    pending -> "已保存，重载电话服务后生效"
                    sim.busy || !loaded && !sim.error -> "正在读取"
                    sim.error -> sim.title
                    else -> "当前 SIM"
                }
                Tool(R.drawable.ic_sim, "SIM 配置", text, if (tools.root) openSim else null) {
                    if (!tools.root) NeedRoot("用来读取和写入 SIM 配置", tools)
                    else if (loaded && sims.isNotEmpty()) Row(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp).height(IntrinsicSize.Min), Arrangement.spacedBy(2.dp)) {
                        sims.forEachIndexed { i, row ->
                            val l = if (i == 0) 20.dp else 6.dp; val r = if (i == sims.lastIndex) 20.dp else 6.dp
                            Column(Modifier.weight(1f).fillMaxHeight().background(c.surfaceContainer, RoundedCornerShape(l, r, r, l)).padding(horizontal = 16.dp, vertical = 12.dp)) {
                                Text(row.sim.name, style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("卡槽 ${row.sim.slot!! + 1} · " + row.state.substringBefore(" · "), style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp), color = c.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
            item {
                val text = if (!live) "在 LSPosed 勾选“系统框架”后重启" else when (tools.mode) {
                    Keys.OFF -> "已关闭"
                    else -> (if (tools.mode == Keys.EXTEND) "底部延伸" else "取色填充") + if (tools.exceptions == 0) " · 无例外" else " · ${tools.exceptions} 个例外"
                }
                Tool(R.drawable.ic_edge, "底部沉浸", text, open = { ctx.startActivity(Intent(ctx, EdgeActivity::class.java)) }) {
                    Box(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp).alpha(if (tools.live == true) 1f else .45f)) {
                        Connected(listOf(0 to "关闭", 1 to "底部延伸", 2 to "取色填充"), tools.mode) { if (tools.live == true) tools.edge(Intent().putExtra(Keys.MODE, it)) }
                    }
                }
            }
            item {
                val apps = tools.clones
                val open = { add: Boolean -> ctx.startActivity(Intent(ctx, CloneActivity::class.java).putExtra("add", add)) }
                Tool(R.drawable.ic_clone, "应用双开", if (!tools.root) "需要 Root 授权" else if (apps == null) "正在读取" else if (apps.isEmpty()) "还没有副本" else "${apps.size} 个副本，点图标直接打开",
                    open = if (tools.root) ({ open(false) }) else null) {
                    if (!tools.root) NeedRoot("用来创建和打开副本", tools)
                    else if (apps != null) Row(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp)) {
                        apps.take(4).forEach { a -> Launcher(a.name, "打开 ${a.name} 副本", { ctx.startActivity(CloneBackend.buildLaunchIntent(ctx, a.pkg, tools.cloneId)) }) { Image(a.icon, null, Modifier.size(48.dp)) } }
                        Launcher("添加", "添加副本", { open(true) }) { Mark(R.drawable.ic_add) }
                        repeat(3 - apps.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
        TopStrip("Pixel 工具箱", list) {
            RoundButton(listOf(R.drawable.ic_auto, R.drawable.ic_sun, R.drawable.ic_moon)[theme], "主题：" + listOf("跟随系统", "亮色模式", "暗色模式")[theme], click = switchTheme)
        }
    }
}

@Composable private fun RowScope.Launcher(name: String, label: String, click: () -> Unit, icon: @Composable () -> Unit) =
    Column(Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).clickable(onClick = click).semantics { contentDescription = label }.padding(vertical = 6.dp), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
        icon()
        Text(name, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    }

@Composable internal fun StatusPage(tools: Tools, back: () -> Unit) {
    val list = rememberLazyListState()
    @Composable fun Fact(icon: Int, title: String, text: String, first: Boolean, last: Boolean) = Segment(first, last, padding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)) {
        Mark(icon)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    LazyColumn(Modifier.fillMaxSize(), list, pagePadding()) {
        item { Text("权限状态", Modifier.padding(start = 8.dp).semantics { heading() }, style = MaterialTheme.typography.displaySmall) }
        item {
            val on = tools.live == true
            Section("LSP 模块")
            Fact(if (on) R.drawable.ic_check else R.drawable.ic_alert, if (on) "已生效" else "未生效", if (on) "底部沉浸使用" else "在 LSPosed 启用“Pixel 工具箱”，然后重启。临时 Root 只能软重启。需要 Android 15 或更高版本。", true, false)
            Spacer(Modifier.height(2.dp))
            Fact(R.drawable.ic_apps, "作用域", "系统框架", false, true)
        }
        item {
            Section("Root")
            Fact(if (tools.root) R.drawable.ic_check else R.drawable.ic_alert, if (tools.root) "已授权" else "未授权", "SIM 配置和应用双开使用", true, tools.root)
            if (!tools.root) Segment(false, true, Modifier.padding(top = 2.dp), enabled = !tools.checking, click = tools::authorize) {
                Text(if (tools.checking) "检查中" else "去授权", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            }
        }
        item {
            val ctx = LocalContext.current
            val repo = stringResource(R.string.repo)
            Section("关于")
            Segment(true, true, padding = PaddingValues(start = 16.dp, end = 20.dp, top = 14.dp, bottom = 14.dp), click = {
                runCatching { check(repo.isNotEmpty()); ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("$repo/releases/latest"))) }
                    .onFailure { Toast.makeText(ctx, if (repo.isEmpty()) "此版本未设置更新地址" else "没有可用的浏览器", Toast.LENGTH_SHORT).show() }
            }) {
                Mark(R.drawable.ic_sync)
                Column(Modifier.weight(1f)) {
                    Text("版本 ${Keys.VERSION}", style = MaterialTheme.typography.titleMedium)
                    Text("在浏览器中查看更新", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Glyph(R.drawable.ic_next, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    TopStrip("权限状态", list, { RoundButton(R.drawable.ic_back, "返回", click = back) })
}
