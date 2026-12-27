package local.pixel.simconfig;

import org.w3c.dom.Document;
import org.w3c.dom.Element;

final class CarrierPolicy {
    static final String SHOW_4G = "show_4g_for_lte_data_icon_bool";
    static final String SHOW_4G_LTE = "show_4glte_for_lte_data_icon_bool";
    static final String VIDEO = "carrier_vt_available_bool";

    static String profile(String carrier, String home) {
        if ("46015".equals(home)) return "CBN";
        if (home.matches("[0-9]{5,6}") && !home.startsWith("460"))
            return home.startsWith("901") ? "UNKNOWN" : "OVERSEAS";
        return carrier;
    }

    /**
     * The card number as Android spells it in its file names. The system decodes it as BCD, which stops at the first
     * letter (IccUtils.bcdToString), while the SIM table keeps the full number. Some China Mobile cards contain letters.
     */
    static String fileIccid(String iccid) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < iccid.length(); i++) {
            char c = iccid.charAt(i);
            if (c >= '0' && c <= '9') out.append(c);
            else if (i % 2 == 0 || (c != 'f' && c != 'F')) break;
        }
        return out.toString();
    }

    /** Last four digits of a phone number, or null when there is no usable number. */
    static String phoneTail(String number) {
        if (number == null) return null;
        String digits = number.replaceAll("[^0-9]", "");
        return digits.length() < 7 ? null : digits.substring(digits.length() - 4);
    }

    /** The files match, but the value the system is actually using does not. Null means it could not be read. */
    static boolean notApplied(String state, String systemVolte) {
        return ("已符合".equals(state) || "已写入".equals(state)) && systemVolte != null && !"true".equals(systemVolte);
    }

    static void overseas(Document doc) {
        ConfigPatch.bool(doc, ConfigPatch.VOLTE);
        ConfigPatch.intArray(doc, ConfigPatch.NR, 1, 2);
    }

    static boolean supports(String carrier) {
        return carrier.equals("CBN") || carrier.equals("1435") || carrier.equals("1436") || carrier.equals("2237");
    }

    static void apply(Document doc, String carrier, boolean full, boolean icon, boolean icon4g, boolean video, String region) {
        if (full) {
            if (!supports(carrier)) throw new IllegalArgumentException("运营商未匹配");
            ConfigPatch.bool(doc, ConfigPatch.VOLTE);
            ConfigPatch.bool(doc, ConfigPatch.DEFAULT);
            ConfigPatch.intArray(doc, ConfigPatch.NR, 1, 2);
            ConfigPatch.bool(doc, "vonr_enabled_bool");
            ConfigPatch.bool(doc, "vonr_on_by_default_bool");
            ConfigPatch.bool(doc, ConfigPatch.VONR_VISIBLE, false);
            ConfigPatch.bool(doc, VIDEO, video);
            ConfigPatch.string(doc, ConfigPatch.ICON, ConfigPatch.ICON_VALUE);
            ConfigPatch.string(doc, ConfigPatch.GRACE, ConfigPatch.GRACE_VALUE);
            if (carrier.equals("1436") || carrier.equals("2237")) ConfigPatch.intArray(doc, ConfigPatch.BANDS, 78);
        }
        if (full || icon) {
            ConfigPatch.bool(doc, SHOW_4G, icon4g);
            ConfigPatch.bool(doc, SHOW_4G_LTE, false);
        }
        if (region == null) return;
        switch (region) {
            case "original" -> {
                Element existing = ConfigPatch.key(doc, ConfigPatch.COUNTRY);
                if (existing != null) doc.getDocumentElement().removeChild(existing);
            }
            case "jp", "us", "gb" -> ConfigPatch.string(doc, ConfigPatch.COUNTRY, region);
            default -> throw new IllegalArgumentException("无效的 SIM 地区代码");
        }
    }
}
