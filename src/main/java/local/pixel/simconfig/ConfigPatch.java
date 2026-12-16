package local.pixel.simconfig;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import javax.xml.parsers.*;
import javax.xml.transform.*;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import org.w3c.dom.*;

/** Offline-testable XML merger. No root acquisition, network or service restart. */
public final class ConfigPatch {
    static final String VERSION = "__carrier_config_package_version__";
    static final String VOLTE = "carrier_volte_available_bool";
    static final String DEFAULT = "enhanced_4g_lte_on_by_default_bool";
    static final String NR = "carrier_nr_availabilities_int_array";
    static final String COUNTRY = "sim_country_iso_override_string";
    static final String ICON = "5g_icon_configuration_string";
    static final String GRACE = "5g_icon_display_grace_period_string";
    static final String BANDS = "additional_nr_advanced_bands_int_array";
    static final String[] CORE_TRUE = {"vonr_enabled_bool", "vonr_on_by_default_bool", "carrier_vt_available_bool"};
    static final String VONR_VISIBLE = "vonr_setting_visibility_bool";
    // Exact standard Android display rules shared by uni-5g/uni-v2/uni-v3 and ctcn5g/ctcnv2.
    static final String ICON_VALUE = "connected_mmwave:5G_Plus,connected:5G,not_restricted_rrc_idle:5G";
    static final String GRACE_VALUE = "connected_mmwave,legacy,30;connected,legacy,30;connected_mmwave,not_restricted_rrc_con,30;connected,not_restricted_rrc_con,30;not_restricted_rrc_idle,not_restricted_rrc_con,30";
    static String stage = "参数检查";
    static final class EmptyOverrideException extends IOException {
        EmptyOverrideException() { super("XML 仅含声明、注释或空白，没有配置根节点"); }
    }

    static void require(boolean condition, String message) throws IOException {
        if (!condition) throw new IOException(message);
    }
    static Document read(String file) throws Exception {
        File f = new File(file);
        require(f.isFile() && f.length() <= 4 * 1024 * 1024, "配置文件缺失或过大");
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        try (InputStream in = new FileInputStream(f)) {
            byte[] buf = new byte[8192]; int n;
            while ((n = in.read(buf)) != -1) { data.write(buf, 0, n); require(data.size() <= 4 * 1024 * 1024, "配置过大"); }
        }
        String text = new String(data.toByteArray(), StandardCharsets.UTF_8);
        require(!text.contains("<!DOCTYPE") && !text.contains("<!ENTITY"), "不支持包含外部实体的 XML");
        String content = text.replaceFirst("^\\uFEFF", "").replaceAll("(?s)<\\?.*?\\?>|<!--.*?-->", "").trim();
        if (content.isEmpty()) throw new EmptyOverrideException();
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setExpandEntityReferences(false);
        Document d = factory.newDocumentBuilder().parse(new ByteArrayInputStream(data.toByteArray()));
        require(d != null && d.getDocumentElement() != null, "XML 解析后没有根节点，未写入；请保留原文件以便检查其格式");
        require("bundle".equals(d.getDocumentElement().getTagName()), "不是支持的 bundle XML，未写入");
        Set<String> names = new HashSet<>();
        for (Element e : children(d.getDocumentElement())) {
            require(e.hasAttribute("name"), "顶层配置缺少 name");
            require(names.add(e.getAttribute("name")), "顶层配置键重复，未写入");
        }
        stripLayout(d.getDocumentElement());
        return d;
    }
    static void stripLayout(Element root) {
        if (!root.getTagName().equals("string")) {
            for (Node n = root.getFirstChild(); n != null;) {
                Node next = n.getNextSibling();
                if (n.getNodeType() == Node.TEXT_NODE && n.getNodeValue().trim().isEmpty()) root.removeChild(n);
                else if (n instanceof Element) stripLayout((Element)n);
                n = next;
            }
        }
    }
    static List<Element> children(Element root) {
        List<Element> out = new ArrayList<>();
        for (Node n = root.getFirstChild(); n != null; n = n.getNextSibling()) if (n instanceof Element) out.add((Element)n);
        return out;
    }
    static Element key(Document d, String name) {
        for (Element e : children(d.getDocumentElement())) if (name.equals(e.getAttribute("name"))) return e;
        return null;
    }
    static boolean matchesKey(Document doc, Element expected) {
        Element actual = key(doc, expected.getAttribute("name"));
        return actual != null && expected.isEqualNode(actual);
    }
    static String version(Document d) throws Exception {
        Element e = key(d, VERSION);
        require(e != null && e.getTagName().equals("string"), "缺少配置包版本字符串");
        String value = e.getTextContent().trim();
        require(value.matches("[0-9]+"), "配置包版本不是数字");
        return value;
    }
    static void put(Document d, Element e) {
        Element old = key(d, e.getAttribute("name"));
        if (old == null) d.getDocumentElement().appendChild(e);
        else if (!old.isEqualNode(e)) d.getDocumentElement().replaceChild(e, old);
    }
    static void bool(Document d, String name) {
        bool(d, name, true);
    }
    static void bool(Document d, String name, boolean value) {
        Element e = d.createElement("boolean"); e.setAttribute("name", name); e.setAttribute("value", Boolean.toString(value)); put(d, e);
    }
    static void intArray(Document d, String name, int... values) {
        Element e = d.createElement("int-array"); e.setAttribute("name", name); e.setAttribute("num", Integer.toString(values.length));
        for (int value : values) { Element item = d.createElement("item"); item.setAttribute("value", Integer.toString(value)); e.appendChild(item); }
        put(d, e);
    }
    static void string(Document d, String name, String value) {
        Element e = d.createElement("string"); e.setAttribute("name", name); e.setTextContent(value);
        put(d, e);
    }
    static Document newBundle(String actualVersion) throws Exception {
        Document d = DocumentBuilderFactory.newInstance().newDocumentBuilder().newDocument();
        d.appendChild(d.createElement("bundle"));
        Element e = d.createElement("string"); e.setAttribute("name", VERSION); e.setTextContent(actualVersion);
        d.getDocumentElement().appendChild(e);
        return d;
    }
    static void androidReadCheck(String file, boolean patched, boolean japan, boolean core, boolean plus) throws Exception {
        // Android's real PersistableBundle reader, invoked on phone before committing a file.
        Class<?> pb;
        try { pb = Class.forName("android.os.PersistableBundle"); }
        catch (ClassNotFoundException desktopTest) { return; }
        try (InputStream in = new FileInputStream(file)) {
            Object bundle = pb.getMethod("readFromStream", InputStream.class).invoke(null, in);
            if (patched) {
                require(Boolean.TRUE.equals(pb.getMethod("getBoolean", String.class).invoke(bundle, VOLTE)), "Android 回读 VoLTE 值不符");
                require(Boolean.TRUE.equals(pb.getMethod("getBoolean", String.class).invoke(bundle, DEFAULT)), "Android 回读默认通话值不符");
                int[] nr = (int[])pb.getMethod("getIntArray", String.class).invoke(bundle, NR);
                require(Arrays.equals(nr, new int[]{1,2}), "Android 回读 NR 数组不符");
                if (japan) require("jp".equals(pb.getMethod("getString", String.class).invoke(bundle, COUNTRY)), "Android 回读 SIM 国家代码不符");
                if (core) {
                    require(ICON_VALUE.equals(pb.getMethod("getString", String.class).invoke(bundle, ICON)), "Android 回读 5G 图标规则不符");
                    require(GRACE_VALUE.equals(pb.getMethod("getString", String.class).invoke(bundle, GRACE)), "Android 回读 5G 图标延时不符");
                    for (String name : CORE_TRUE) require(Boolean.TRUE.equals(pb.getMethod("getBoolean", String.class).invoke(bundle, name)), "Android 回读模块通话开关不符");
                    require(Boolean.TRUE.equals(pb.getMethod("containsKey", String.class).invoke(bundle, VONR_VISIBLE)) && Boolean.FALSE.equals(pb.getMethod("getBoolean", String.class).invoke(bundle, VONR_VISIBLE)), "Android 回读 VoNR 入口配置不符");
                }
                if (plus) {
                    require(Arrays.equals((int[])pb.getMethod("getIntArray", String.class).invoke(bundle, BANDS), new int[]{78}), "Android 回读 5G+ 频段不符");
                }
            }
        }
    }
    static void merge(String base, String existing, String output, String actualVersion, boolean japan, String carrierId) throws Exception {
        // Cache suffix is Android specificCarrierId. Only verified mainland IDs are matched.
        boolean plus = carrierId.equals("1436") || carrierId.equals("2237");
        boolean core = plus || carrierId.equals("1435");
        stage = "读取原厂缓存";
        Document baseline = read(base);
        require(version(baseline).equals(actualVersion), "原厂缓存版本与当前运营商配置包不一致，请先让手机正常生成配置");
        Document out;
        if (existing.equals("-")) {
            out = newBundle(actualVersion);
        } else {
            stage = "读取已有覆盖";
            boolean rebuiltEmpty = false;
            try { out = read(existing); }
            catch (EmptyOverrideException empty) { out = newBundle(actualVersion); rebuiltEmpty = true; }
            require(version(out).equals(actualVersion), "已有覆盖文件版本不匹配；为保留其内容，本次未修改");
            stage = "Android 回读已有覆盖";
            if (!rebuiltEmpty) androidReadCheck(existing, false, false, false, false);
        }
        stage = "生成配置项";
        bool(out, VOLTE); bool(out, DEFAULT); intArray(out, NR, 1, 2);
        if (core) {
            string(out, ICON, ICON_VALUE); string(out, GRACE, GRACE_VALUE);
            for (String name : CORE_TRUE) bool(out, name);
            bool(out, VONR_VISIBLE, false);
        }
        if (plus) intArray(out, BANDS, 78);
        if (japan) string(out, COUNTRY, "jp");
        stage = "XML 序列化";
        Transformer t = TransformerFactory.newInstance().newTransformer();
        t.setOutputProperty(OutputKeys.ENCODING, "UTF-8");
        t.setOutputProperty(OutputKeys.INDENT, "yes");
        try (FileOutputStream stream = new FileOutputStream(output)) {
            t.transform(new DOMSource(out), new StreamResult(stream)); stream.getFD().sync();
        }
        stage = "回读生成文件";
        require(version(read(output)).equals(actualVersion), "生成文件版本回读失败");
        stage = "Android 回读生成文件";
        androidReadCheck(output, true, japan, core, plus);
        System.out.println("XML 已生成并通过回读：VoLTE=true，默认增强4G=true，NR=[1,2]");
    }
    public static void main(String[] args) {
        try {
            if (args.length == 2 && args[0].equals("version")) { stage = "读取缓存版本"; System.out.println(version(read(args[1]))); }
            else if (args.length >= 5 && args.length <= 7 && args[0].equals("merge")) {
                boolean japan = false; String carrierId = "";
                for (int i = 5; i < args.length; i++) {
                    if (args[i].equals("jp") && !japan) japan = true;
                    else if (args[i].matches("carrier=(-1|[0-9]+)") && carrierId.isEmpty()) carrierId = args[i].substring(8);
                    else throw new IOException("参数不正确");
                }
                merge(args[1], args[2], args[3], args[4], japan, carrierId);
            }
            else if (args.length == 2 && args[0].equals("validate")) { read(args[1]); androidReadCheck(args[1], false, false, false, false); }
            else throw new IOException("参数不正确");
        } catch (Throwable e) {
            Throwable cause = e; while (cause.getCause() != null) cause = cause.getCause();
            // Do not leak file paths containing SIM identifiers through parser exceptions.
            String message = cause instanceof IOException && cause.getMessage() != null && !cause.getMessage().contains("/") && !cause.getMessage().contains("\\") ? cause.getMessage() : cause.getClass().getSimpleName();
            System.err.println("配置处理失败：" + message + "；阶段=" + stage);
            if (!(cause instanceof IOException)) {
                StackTraceElement[] trace = cause.getStackTrace();
                for (int i = 0; i < Math.min(2, trace.length); i++) {
                    StackTraceElement f = trace[i];
                    System.err.println("位置：" + f.getClassName() + "." + f.getMethodName() + ":" + f.getLineNumber());
                }
                for (StackTraceElement f : e.getStackTrace()) if (f.getClassName().equals("ConfigPatch")) {
                    System.err.println("调用：ConfigPatch." + f.getMethodName() + ":" + f.getLineNumber()); break;
                }
            }
            System.exit(2);
        }
    }
}

