package local.pixel.simconfig

import android.content.Context
import android.util.AtomicFile
import java.io.File
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.TimeUnit
import org.json.JSONObject
import org.w3c.dom.Document
import org.w3c.dom.Element
import javax.xml.transform.TransformerFactory
import javax.xml.transform.dom.DOMSource
import javax.xml.transform.stream.StreamResult

internal data class Sim(val id: String, val carrier: String, val base: String?, val slot: Int? = null,
    val conflict: Boolean = false, val home: String = "", val provider: String = "", val network: String = "", val roaming: String = "", val dataRoaming: String = "",
    // Android names its per-SIM config files by the specific carrier id, which can differ from the carrier id.
    val fileId: String = carrier,
    // The card number inside those file names; shorter than [id] when the number contains a letter.
    val fileIccid: String = CarrierPolicy.fileIccid(id), val phoneTail: String? = null,
    /** The system itself reported [fileId]. */
    val sure: Boolean = false,
    /** Several system files exist and the system did not say which one it reads. */
    val unclear: Boolean = false) {
    val profile get() = if (conflict) "UNKNOWN" else CarrierPolicy.profile(carrier, home)
    val overseas get() = profile == "OVERSEAS"
    val area: String get() = HomeArea.label(home)
    val name: String get() = when (profile) { "CBN" -> "中国广电"; "OVERSEAS" -> if (provider.isBlank()) HomeArea.label(home) else provider; "1435" -> "中国移动"; "1436" -> "中国联通"; "2237" -> "中国电信"; else -> "运营商 $carrier" }
    val label get() = slot?.let { "卡槽 ${it + 1} · $name" } ?: "$name · $tail"
    val suffix get() = "$fileIccid-$fileId.xml"
    /** Only the start of the number is known, and every card with the same start uses the same file. */
    val shared get() = !fileIccid.equals(id, true) || id.length < 15
    /** Always says which number it is: phone numbers and card numbers end differently. */
    val tail get() = when { phoneTail != null -> "手机号尾号 $phoneTail"; id.length < 15 -> "卡号开头 $id"; else -> "卡号尾号 ${id.takeLast(4)}" }
}
internal data class SimResult(val sim: Sim, val state: String, val fields: Map<String, Pair<String?, String?>> = emptyMap(), val canRestore: Boolean = false,
    val live: Map<String, String>? = null, val liveStatus: String? = null, val savedSource: String? = null,
    val reloadPending: Boolean = false)
internal data class Policy(val icon4g: Boolean = true, val video: Boolean = false, val region: String? = null)
internal enum class Action { FULL, OVERSEAS, REGION, ICON, RESTORE, RESET }

internal class CarrierEngine(private val context: Context) {
    private val dir = "/data/user_de/0/com.android.phone/files"
    private val prefix = "carrierconfig-com.google.android.carrier-"
    private val pattern = Regex("^"+Regex.escape(prefix)+"(override-)?([0-9A-Fa-f]{4,40})-(-1|[0-9]+)\\.xml$")
    private val prefs = context.getSharedPreferences("card-policy", Context.MODE_PRIVATE)
    private val scratch = File(context.cacheDir, "carrier-snapshot").apply { mkdirs() }
    private var rootArgs = listOf("su", "-c")
    private fun q(v: String) = "'" + v.replace("'", "'\"'\"'") + "'"
    private fun run(command: String, args: List<String> = rootArgs): Pair<Int, ByteArray> {
        val output = File.createTempFile("root-", ".log", scratch)
        try {
            val process = net.codex.nativeclone.Su.start(ProcessBuilder(args + command).redirectErrorStream(true).redirectOutput(output))
            if (!process.waitFor(25, TimeUnit.SECONDS)) {
                process.destroyForcibly()
                error("Root 操作超时")
            }
            require(output.length() <= 6L * 1024 * 1024) { "配置输出过大" }
            return process.exitValue() to output.readBytes()
        } finally { output.delete() }
    }
    private fun root(command: String, stage: String = "配置操作"): String {
        val (code, out) = run(command)
        check(code == 0) {
            val diagnostic = out.decodeToString()
            val kind = when {
                diagnostic.contains("permission denied", true) || diagnostic.contains("not allowed", true) -> "权限被拒绝"
                diagnostic.contains("no such file", true) -> "目录或文件不存在"
                else -> "命令未成功"
            }
            "$stage：$kind（退出码 $code）"
        }
        return out.decodeToString().trim()
    }
    fun identify() {
        val (code, out) = run("/system/bin/id -u")
        check(code == 0 && out.decodeToString().lineSequence().any { it.trim() == "0" }) {
            "未取得 Root 权限（退出码 $code）。请在 KernelSU 或其他 Root 管理器中授权「Pixel SIM 配置」，再点重新检查。"
        }
        val probe = "[ -d ${q(dir)} ] && [ -r ${q(dir)} ]"
        if (run(probe).first == 0) return
        // Root may initially inherit Android's app-private mount namespace.
        // Use the installed Root manager's global-namespace option only if needed.
        for (option in listOf("--mount-master", "-mm")) {
            val candidate = listOf("su", option, "-c")
            if (run("/system/bin/id -u; $probe", candidate).let { (exit, output) ->
                exit == 0 && output.decodeToString().lineSequence().any { it.trim() == "0" }
            }) {
                rootArgs = candidate
                return
            }
        }
        error("已取得 Root，但看不到运营商配置目录。请检查 Root 管理器的挂载命名空间设置。")
    }
    fun configStamp(): String = root(
        "for f in ${q(dir)}/${prefix}*.xml; do [ -f \"\$f\" ] || continue; stat -c '%n|%i|%s|%y' \"\$f\" || exit 1; done",
        "检查配置文件变化"
    )
    fun restartPhoneService(): String {
        identify()
        val telecom = context.getSystemService(android.telecom.TelecomManager::class.java)
            ?: error("无法确认通话状态")
        val pid = root("/system/bin/pidof com.android.phone", "查找电话服务")
        check(pid.matches(Regex("[1-9][0-9]*")) && pid != "1") { "无法唯一识别电话服务，未执行重载" }
        check(!telecom.isInCall) { "当前正在通话，通话结束后再重载" }
        root("[ \"\$(/system/bin/pidof com.android.phone)\" = '$pid' ] && /system/bin/kill -KILL $pid", "重载电话服务")
        return pid
    }

    fun phoneServiceRestarted(previousPid: String): Boolean {
        val (code, out) = run("/system/bin/pidof com.android.phone")
        val currentPid = out.decodeToString().trim()
        return code == 0 && currentPid.matches(Regex("[1-9][0-9]*")) && currentPid != previousPid
    }
    fun cards(): Pair<List<Sim>, Boolean> {
        val files = root("/system/bin/ls -1 ${q(dir)}", "读取运营商配置目录").lineSequence().mapNotNull { pattern.matchEntire(it) }.toList()
        val query = "content query --uri content://telephony/siminfo --projection icc_id:sim_id:carrier_id"
        val expanded = run(query + ":mcc_string:mnc_string:carrier_name")
        val (code, out) = if (expanded.first == 0 && expanded.second.decodeToString().contains("mcc_string=")) expanded else run(query)
        val slots = mutableMapOf<String, Pair<Int,String>>()
        val raw = out.decodeToString()
        val slotPattern = Regex("icc_id=([0-9A-Fa-f]{8,40}), sim_id=([0-9]+), carrier_id=(-1|[0-9]+)")
        for (m in slotPattern.findAll(raw)) slots[m.groupValues[1].uppercase()] = m.groupValues[2].toInt() to m.groupValues[3]
        val redactedActive = Regex("sim_id=[0-9]+").findAll(raw).count() != slots.size
        val identified = code == 0 && (raw.contains("No result found") || raw.startsWith("Row:")) && !redactedActive
        val subs = runCatching { context.getSystemService(android.telephony.SubscriptionManager::class.java)
            .activeSubscriptionInfoList.orEmpty() }.getOrDefault(emptyList())
        val specific = slots.mapNotNull { (id, info) ->
            val sub = subs.singleOrNull { it.simSlotIndex == info.first } ?: return@mapNotNull null
            if (!identified || (!sub.iccId.isNullOrBlank() && !sub.iccId.equals(id, true))) return@mapNotNull null
            runCatching { context.getSystemService(android.telephony.TelephonyManager::class.java)
                .createForSubscriptionId(sub.subscriptionId).simSpecificCarrierId }.getOrNull()
                ?.takeIf { it >= 0 }?.let { id to it.toString() }
        }.toMap()
        val named = files.groupBy { it.groupValues[2].uppercase() }
        val claimed = slots.keys.map { CarrierPolicy.fileIccid(it) }.toSet()
        val inserted = slots.map { (id, slot) ->
            val variants = named[CarrierPolicy.fileIccid(id)].orEmpty()
            // Only the file the system itself reads counts for an inserted card.
            val bases = variants.filter { it.groupValues[1].isEmpty() }
            val system = specific[id]
            val file = system ?: (bases.firstOrNull { it.groupValues[3] == slot.second } ?: bases.distinctBy { it.groupValues[3] }.singleOrNull())?.groupValues?.get(3) ?: slot.second
            Sim(id, slot.second, bases.firstOrNull { it.groupValues[3] == file }?.value, slot.first, fileId = file, sure = system != null,
                unclear = system == null && bases.distinctBy { it.groupValues[3] }.size > 1)
        }
        // A name with a letter was written by an older version of this app; the system never reads it.
        val all = (inserted + named.filterKeys { it !in claimed && it == CarrierPolicy.fileIccid(it) }.map { (_, variants) ->
            val candidates = variants.filter { it.groupValues[1].isEmpty() }.ifEmpty { variants }
            val choice = candidates.distinctBy { it.groupValues[3] }.singleOrNull()
                ?: return@map Sim(variants.first().groupValues[2], "-1", null)
            val same = variants.filter { it.groupValues[3] == choice.groupValues[3] }
            Sim(choice.groupValues[2], choice.groupValues[3], same.firstOrNull { it.groupValues[1].isEmpty() }?.value)
        }).toMutableList()
        for ((key, value) in prefs.all) {
            if (!key.startsWith("paused-card:") || value !is String) continue
            val parts = value.split(':')
            if (parts[0].uppercase() in claimed) continue // The same files as a card in the phone.
            if (parts.size == 2 && parts[0].matches(Regex("[0-9A-Fa-f]{8,40}")) && parts[1].matches(Regex("-1|[0-9]+"))
                && all.none { it.id.equals(parts[0], true) }) all += Sim(parts[0], parts[1], null)
        }
        val metadata = Regex("""icc_id=([0-9A-Fa-f]{8,40}), sim_id=-?[0-9]+, carrier_id=-?[0-9]+, mcc_string=([0-9]{3}), mnc_string=([0-9]{2,3}), carrier_name=([^\r\n]*)""")
            .findAll(raw).associate { it.groupValues[1].uppercase() to it.groupValues }
        val phones = phoneTails()
        return all.map { found ->
            val card = found.copy(phoneTail = phones[found.id.uppercase()])
            val meta = metadata[card.id.uppercase()]
            val home = meta?.let { it[2] + it[3] }.orEmpty()
            val basic = card.copy(home = home, provider = meta?.get(4)?.takeUnless { it == "NULL" }.orEmpty())
            val sub = subs.singleOrNull { it.simSlotIndex == card.slot } ?: return@map basic
            if (!identified || (!sub.iccId.isNullOrBlank() && !sub.iccId.equals(card.id, true))) return@map basic
            val tm = context.getSystemService(android.telephony.TelephonyManager::class.java).createForSubscriptionId(sub.subscriptionId)
            val net = runCatching { tm.networkOperator }.getOrNull().orEmpty()
            val simCode = if (sub.mccString == null || sub.mncString == null) "" else sub.mccString + sub.mncString
            if (home.isNotBlank() && simCode.isNotBlank() && simCode != home) return@map basic.copy(conflict = true)
            basic.copy(home = simCode.takeIf { it.matches(Regex("[0-9]{5,6}")) } ?: home,
                provider = sub.carrierName?.toString().orEmpty().ifBlank { basic.provider },
                network = if (net.isBlank()) "暂无网络信息" else runCatching { tm.networkOperatorName }.getOrNull().orEmpty() + " " + net + " · " + HomeArea.label(net),
                roaming = if (net.isBlank()) "未知" else runCatching { if (tm.isNetworkRoaming) "正在漫游" else "未漫游" }.getOrDefault("未知"),
                dataRoaming = when (sub.dataRoaming) { 1 -> "开启"; 0 -> "关闭"; else -> "未知" })
        }.sortedWith(compareBy<Sim> { it.slot ?: Int.MAX_VALUE }.thenBy { it.id }) to identified
    }
    /** Phone number endings by card number. The network reports the number once VoLTE is registered; the SIM itself often has none. */
    private fun phoneTails(): Map<String, String> = runCatching {
        val query = "content query --uri content://telephony/siminfo --projection icc_id"
        val full = run("$query:phone_number_source_ims:phone_number_source_carrier:number").second.decodeToString()
        // Android 12 has only the last of the three.
        val out = if (full.contains("phone_number_source_ims=")) full else run("$query:number").second.decodeToString()
        Regex("""icc_id=([0-9A-Fa-f]{8,40})(?:, phone_number_source_ims=([^,\r\n]*), phone_number_source_carrier=([^,\r\n]*))?, number=([^,\r\n]*)""")
            .findAll(out).mapNotNull { m ->
                m.groupValues.drop(2).firstNotNullOfOrNull { CarrierPolicy.phoneTail(it) }?.let { m.groupValues[1].uppercase() to it }
            }.toMap()
    }.getOrDefault(emptyMap())
    private fun key(sim: Sim) = sha(sim.id.uppercase().encodeToByteArray())
    fun needsAutomaticCache(sim: Sim) = sim.slot != null && sim.base == null && reason(sim) == null
    private fun snapshot(sim: Sim) = AtomicFile(File(context.filesDir, "${key(sim)}-last-read.json"))
    fun rememberRead(row: SimResult) {
        val values = row.fields.mapNotNull { (key, pair) -> pair.first?.let { key to it } }.toMap()
            .ifEmpty { row.live.orEmpty() }
        if (values.isEmpty()) return
        val file = snapshot(row.sim)
        val json = JSONObject(values)
        if (runCatching { JSONObject(file.readFully().decodeToString()).let { old ->
            old.length() == values.size && values.all { (key, value) -> old.optString(key) == value }
        } }.getOrDefault(false)) return
        val stream = file.startWrite()
        try { stream.write(json.toString().encodeToByteArray()); file.finishWrite(stream) }
        catch (e: Exception) { file.failWrite(stream); throw e }
    }
    private fun lastRead(sim: Sim): Map<String, Pair<String?, String?>> = runCatching {
        val json = JSONObject(snapshot(sim).readFully().decodeToString())
        json.keys().asSequence().associateWith { json.getString(it) to null }
    }.getOrDefault(emptyMap())
    private fun sha(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    private fun target(sim: Sim) = "${prefix}override-${sim.suffix}"
    private fun backup(sim: Sim) = AtomicFile(File(context.filesDir, "${key(sim)}-${sim.fileId}.json"))
    private fun bytes(name: String): ByteArray? {
        check(pattern.matches(name))
        val path = q("$dir/$name")
        val (code, bytes) = run("[ ! -L $path ] || exit 12; [ -e $path ] || exit 44; [ -f $path ] || exit 12; cat $path")
        if (code == 44) return null
        check(code == 0 && bytes.size <= 4 * 1024 * 1024) { "无法读取配置" }
        return bytes
    }
    private fun parse(bytes: ByteArray): Document {
        val file = File.createTempFile("xml-", ".xml", scratch)
        try { file.writeBytes(bytes); return ConfigPatch.read(file.path) } finally { file.delete() }
    }
    private fun pack(bytes: ByteArray?) = bytes?.let { Base64.getEncoder().encodeToString(it) } ?: JSONObject.NULL
    private fun unpack(json: JSONObject, name: String) = if (json.isNull(name)) null else Base64.getDecoder().decode(json.getString(name))
    /** A backup made under the old, wrong file name cannot be put back. */
    private fun restorable(sim: Sim) = backup(sim).baseFile.exists() && runCatching {
        JSONObject(backup(sim).readFully().decodeToString()).optString("file", "${prefix}override-${sim.id}-${sim.fileId}.xml").equals(target(sim), true)
    }.getOrDefault(false)
    private fun save(sim: Sim, old: ByteArray?, new: ByteArray, policy: Policy) {
        val record = JSONObject().put("file", target(sim)).put("before", pack(old)).put("after", sha(new))
            .put("icon", policy.icon4g).put("video", policy.video)
        val file = backup(sim)
        val stream = file.startWrite()
        try { stream.write(record.toString().encodeToByteArray()); file.finishWrite(stream) }
        catch (e: Exception) { file.failWrite(stream); throw e }
    }
    private fun digestGuard(path: String, current: ByteArray?) = if (current == null) "[ ! -e $path ] && [ ! -L $path ]"
        else "[ -f $path ] && [ ! -L $path ] && [ \"\$(sha256sum $path | cut -d' ' -f1)\" = '${sha(current)}' ]"
    private fun replace(name: String, old: ByteArray?, new: ByteArray?, base: String, verifySim: Sim? = null) {
        val target = q("$dir/$name")
        val metadata = q("$dir/$base")
        val guard = digestGuard(target, old)
        if (new == null) {
            root("$guard || exit 15; rm -f $target")
            check(bytes(name) == null) { "删除覆盖后回读不一致" }
            return
        }
        val staged = File.createTempFile("write-", ".xml", scratch).apply { writeBytes(new) }
        try {
            val command = """
                $guard || exit 15
                [ -f $metadata ] && [ ! -L $metadata ] || exit 16
                f=$(mktemp ${q("$dir/.pixel-sim.XXXXXX")}) || exit 17
                trap 'rm -f "${'$'}f"' EXIT
                owner=$(stat -c %u:%g $metadata) && mode=$(stat -c %a $metadata) && label=$(ls -Zd $metadata | cut -d' ' -f1) || exit 18
                case "${'$'}label" in u:object_r:*) ;; *) exit 19;; esac
                ${if (verifySim != null) """[ "${'$'}owner:${'$'}mode:${'$'}label" = '1001:1001:600:u:object_r:radio_data_file:s0' ] || exit 21""" else ":"}
                cat ${q(staged.path)} > "${'$'}f" && chown "${'$'}owner" "${'$'}f" && chmod "${'$'}mode" "${'$'}f" && chcon "${'$'}label" "${'$'}f" || exit 20
                $guard || exit 15
                mv -f "${'$'}f" $target
            """.trimIndent()
            if (verifySim != null) {
                val (cards, identified) = cards()
                check(identified && cards.any { it.slot == verifySim.slot && it.carrier == verifySim.carrier && it.fileId == verifySim.fileId &&
                    it.id.equals(verifySim.id, true) }) { "当前 SIM 已变化，请重新检查后再写入" }
            }
            root(command)
            check(bytes(name)?.contentEquals(new) == true) { "写入后文件回读不一致" }
        } finally { staged.delete() }
    }
    fun stored(sim: Sim) = Policy(prefs.getBoolean("icon"+key(sim), true), prefs.getBoolean("video"+key(sim), false))
    private fun reason(sim: Sim) = prefs.getString("manual"+key(sim), null)
    private fun setState(sim: Sim, reason: String?, policy: Policy) {
        val id = key(sim)
        val edit = prefs.edit().putString("manual"+id, reason).putBoolean("icon"+id, policy.icon4g)
            .putBoolean("video"+id,policy.video)
        if (reason == null) edit.remove("paused-card:$id") else edit.putString("paused-card:$id", "${sim.id}:${sim.carrier}")
        check(edit.commit()) { "无法保存该卡的操作状态" }
    }
    private fun value(element: Element?) = element?.let {
        when (it.tagName) {
            "int-array", "string-array", "long-array", "double-array", "boolean-array" ->
                ConfigPatch.children(it).joinToString(", ", "[", "]") { item -> item.getAttribute("value") }
            "string" -> it.textContent
            else -> if (it.hasAttribute("value")) it.getAttribute("value") else it.textContent
        }
    }
    private fun plan(doc: Document, sim: Sim, policy: Policy, action: Action) {
        if (action == Action.OVERSEAS) {
            require(sim.overseas) { "请仅选择境外卡" }
            CarrierPolicy.overseas(doc)
            return
        }
        CarrierPolicy.apply(doc, sim.profile, action == Action.FULL, action == Action.ICON, policy.icon4g,
            policy.video, policy.region.takeIf { action == Action.FULL || action == Action.REGION })
    }
    private fun serialize(doc: Document): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        TransformerFactory.newInstance().newTransformer().transform(DOMSource(doc), StreamResult(out))
        return out.toByteArray()
    }
    private fun packageVersion() = Regex("versionCode=([0-9]+)").find(root("dumpsys package com.google.android.carrier | grep -m 1 'versionCode='"))
        ?.groupValues?.get(1) ?: error("无法获取运营商配置包版本")
    private fun source(base: String, actual: ByteArray?) : Pair<Document, Document> {
        val original = parse(bytes(base) ?: error("系统仍在生成此卡配置"))
        val version = ConfigPatch.version(original)
        val override = if (actual == null || actual.isEmpty()) ConfigPatch.newBundle(version) else parse(actual)
        check(ConfigPatch.version(override) == version) { "现有覆盖文件版本不匹配" }
        return original to override
    }
    fun inspect(sim: Sim, note: String? = null): SimResult {
        val canRestore = restorable(sim)
        val state = reason(sim)
        val base = sim.base
        val actual = bytes(target(sim))
        if (base == null) {
            val doc = actual?.takeIf { it.isNotEmpty() }?.let(::parse)
            val present = doc?.let {
                ConfigPatch.children(doc.documentElement).associate { it.getAttribute("name") to (value(it) to null) }
            }.orEmpty()
            val complete = doc != null && CarrierPolicy.supports(sim.profile) &&
                ConfigPatch.children(ConfigPatch.newBundle(ConfigPatch.version(doc)).also { plan(it, sim, stored(sim), Action.FULL) }.documentElement)
                    .all { ConfigPatch.matchesKey(doc, it) }
            val saved = if (present.isEmpty() && sim.slot == null) lastRead(sim) else emptyMap()
            return SimResult(sim, note ?: state ?: if (complete) "已符合" else "等待系统生成",
                fields = present.ifEmpty { saved }, canRestore = canRestore,
                savedSource = when { present.isNotEmpty() -> "本地覆盖文件"; saved.isNotEmpty() -> "上次读取记录"; else -> null })
        }
        val (original, override) = source(base, actual)
        val expected = ConfigPatch.newBundle(ConfigPatch.version(original))
        val known = CarrierPolicy.supports(sim.profile)
        if (known) plan(expected, sim, stored(sim), Action.FULL)
        val keys = (ConfigPatch.children(original.documentElement) + ConfigPatch.children(override.documentElement) +
            ConfigPatch.children(expected.documentElement)).map { it.getAttribute("name") }.distinct().sorted()
        val fields = keys.associateWith { value(ConfigPatch.key(override,it) ?: ConfigPatch.key(original,it)) to value(ConfigPatch.key(expected,it)) }
        val matches = ConfigPatch.children(expected.documentElement).all {
            val name = it.getAttribute("name")
            name == ConfigPatch.VERSION || ConfigPatch.matchesKey(override, it)
        }
        return SimResult(sim, note ?: state ?: if (sim.overseas) "境外卡 · 手动管理" else if (!known) "运营商未匹配" else if (matches) "已符合" else "未写入", fields, canRestore)
    }
    fun apply(sim: Sim, action: Action, policy: Policy = stored(sim)): SimResult {
        val base = sim.base
        val name = target(sim)
        val old = bytes(name)
        val previous = stored(sim)
        if (action != Action.RESET && action != Action.RESTORE)
            check(!sim.unclear) { "这张卡有多份系统配置，无法确定用哪一份。请允许电话权限，再重新检查" }
        when (action) {
            Action.RESET -> {
                // Keep a read-only display record before deleting the phone's per-SIM files.
                runCatching { rememberRead(inspect(sim)) }
                // Remove only exact cache files for this ICCID; unrelated and no-SIM files are untouched.
                val names = root("ls -1 ${q(dir)}").lines().filter { pattern.matchEntire(it)?.groupValues?.get(2)?.let { id -> id.equals(sim.fileIccid, true) || id.equals(sim.id, true) } == true }
                val originals = names.associateWith { bytes(it) ?: error("配置在确认后发生变化") }
                setState(sim, "已重置 · 仅手动写入", Policy())
                try {
                    val guards = originals.map { (file, content) -> digestGuard(q("$dir/$file"), content) }
                    if (names.isNotEmpty()) root(guards.joinToString(" && ") + " || exit 15; rm -- " + names.joinToString(" ") { q("$dir/$it") })
                    check(names.all { bytes(it) == null }) { "部分缓存未清除或已由系统重新生成" }
                } catch (e: Exception) { throw IllegalStateException("重置未验证", e) }
                backup(sim).delete()
                return SimResult(sim.copy(base = null), "已重置 · 仅手动写入", reloadPending = sim.slot != null)
            }
            Action.RESTORE -> {
                val record = JSONObject(backup(sim).readFully().decodeToString())
                check(old?.let(::sha) == record.getString("after")) { "文件后来发生变化，不能覆盖恢复" }
                val previousReason = reason(sim)
                setState(sim, "已恢复 · 仅手动写入", Policy(record.getBoolean("icon"),record.getBoolean("video")))
                try { replace(name, old, unpack(record,"before"), base ?: name) }
                catch (e: Exception) {
                    if (runCatching { bytes(name)?.contentEquals(old ?: ByteArray(0)) == true }.getOrDefault(false))
                        setState(sim, previousReason, previous)
                    throw e
                }
                backup(sim).delete()
                return inspect(sim).copy(reloadPending = sim.slot != null)
            }
            else -> {
                val standalone = base == null
                if (standalone) {
                    check(sim.slot != null && CarrierPolicy.supports(sim.profile)) {
                        "缺少系统缓存，请插入此卡并确认运营商后再手动写入"
                    }
                    // Without the system's own file, the name is only certain when the system named the carrier itself.
                    check(sim.sure) {
                        "系统还没有生成这张卡的配置。请允许电话权限，等信号恢复后重新检查"
                    }
                }
                if (action == Action.FULL && !CarrierPolicy.supports(sim.profile)) return inspect(sim)
                val currentVersion = if (standalone) packageVersion() else null
                val doc = if (base != null) source(base, old).second
                    else old?.takeIf { it.isNotEmpty() }?.let(::parse) ?: ConfigPatch.newBundle(checkNotNull(currentVersion))
                val before = doc.documentElement.cloneNode(true)
                plan(doc, sim, policy, action)
                val effective = when (action) {
                    Action.FULL -> policy.copy(region = null)
                    Action.ICON -> previous.copy(icon4g = policy.icon4g)
                    else -> previous
                }
                val block = if (action == Action.FULL) null else reason(sim)
                if (before.isEqualNode(doc.documentElement)) {
                    setState(sim, block, effective)
                    return inspect(sim)
                }
                check(ConfigPatch.version(doc) == (currentVersion ?: packageVersion())) { "缓存版本过期，等待系统刷新" }
                val updated = serialize(doc)
                check(parse(updated).documentElement.isEqualNode(doc.documentElement)) { "新配置回读不一致" }
                val parsed = android.os.PersistableBundle.readFromStream(updated.inputStream())
                check(parsed.getString(ConfigPatch.VERSION) == ConfigPatch.version(doc)) { "Android 无法读取写入后的配置版本" }
                val file = backup(sim)
                val priorBackup = if (file.baseFile.exists()) file.readFully() else null
                save(sim, old, updated, previous)
                try { replace(name, old, updated, base ?: "${prefix}nosim.xml", sim.takeIf { standalone }) }
                catch (e: Exception) {
                    // Retain the new snapshot if the commit did happen before readback failed.
                    if (runCatching { bytes(name)?.let { old != null && it.contentEquals(old) } ?: (old == null) }.getOrDefault(false)) {
                        if (priorBackup == null) file.delete() else {
                            val stream = file.startWrite()
                            try { stream.write(priorBackup); file.finishWrite(stream) } catch (failure: Exception) { file.failWrite(stream); throw failure }
                        }
                    }
                    throw e
                }
                setState(sim, block, effective)
                return inspect(sim, block ?: "已写入").copy(reloadPending = sim.slot != null)
            }
        }
    }
}
