package local.pixel.simconfig;

import org.w3c.dom.Document;

public final class CarrierPolicyTest {
    public static void main(String[] args) throws Exception {
        // Same result as IccUtils.bcdToString on the card's own bytes.
        assert "89860012345678901234".equals(CarrierPolicy.fileIccid("89860012345678901234"));
        assert "898600".equals(CarrierPolicy.fileIccid("898600A1234567890123")) && "898600".equals(CarrierPolicy.fileIccid("898600a1234567890123"));
        assert "8986001".equals(CarrierPolicy.fileIccid("8986001B234567890123"));
        assert "8986001234".equals(CarrierPolicy.fileIccid("8986001F234D567890"));
        assert "8986001234567890123".equals(CarrierPolicy.fileIccid("8986001234567890123F"));
        assert "1234".equals(CarrierPolicy.phoneTail("+8613800001234")) && "1234".equals(CarrierPolicy.phoneTail("138 0000 1234"));
        assert CarrierPolicy.phoneTail("NULL") == null && CarrierPolicy.phoneTail("") == null && CarrierPolicy.phoneTail(null) == null && CarrierPolicy.phoneTail("10000") == null;
        Document mobile = ConfigPatch.newBundle("61");
        Document missing = ConfigPatch.newBundle("61");
        ConfigPatch.bool(mobile, ConfigPatch.VOLTE);
        assert !ConfigPatch.matchesKey(missing, ConfigPatch.key(mobile, ConfigPatch.VOLTE)) : "missing node must not be compared via Android DOM";
        ConfigPatch.string(mobile, "unrelated_value", "preserved");
        CarrierPolicy.apply(mobile, "1435", true, false, true, false, null);
        assert "true".equals(ConfigPatch.key(mobile, ConfigPatch.VOLTE).getAttribute("value"));
        assert "false".equals(ConfigPatch.key(mobile, CarrierPolicy.VIDEO).getAttribute("value"));
        assert "true".equals(ConfigPatch.key(mobile, CarrierPolicy.SHOW_4G).getAttribute("value"));
        assert ConfigPatch.key(mobile, ConfigPatch.BANDS) == null;
        assert ConfigPatch.key(mobile, ConfigPatch.COUNTRY) == null;
        var before = mobile.getDocumentElement().cloneNode(true);
        CarrierPolicy.apply(mobile, "1435", true, false, true, false, null);
        assert before.isEqualNode(mobile.getDocumentElement());
        for (String code : new String[]{"jp","us","gb"}) {
            CarrierPolicy.apply(mobile, "1435", false, false, false, false, code);
            assert code.equals(ConfigPatch.key(mobile, ConfigPatch.COUNTRY).getTextContent());
            assert "true".equals(ConfigPatch.key(mobile, CarrierPolicy.SHOW_4G).getAttribute("value"));
        }
        CarrierPolicy.apply(mobile, "1435", true, false, false, false, null);
        assert "gb".equals(ConfigPatch.key(mobile, ConfigPatch.COUNTRY).getTextContent());
        assert "false".equals(ConfigPatch.key(mobile, CarrierPolicy.SHOW_4G).getAttribute("value"));
        CarrierPolicy.apply(mobile, "1435", false, false, false, false, "original");
        assert ConfigPatch.key(mobile, ConfigPatch.COUNTRY) == null;
        assert "preserved".equals(ConfigPatch.key(mobile, "unrelated_value").getTextContent());
        for (String carrier : new String[]{"1436","2237"}) {
            var doc = ConfigPatch.newBundle("61");
            CarrierPolicy.apply(doc, carrier, true, false, true, true, null);
            assert "78".equals(ConfigPatch.children(ConfigPatch.key(doc, ConfigPatch.BANDS)).get(0).getAttribute("value"));
            assert "true".equals(ConfigPatch.key(doc, CarrierPolicy.VIDEO).getAttribute("value"));
        }
        assert !CarrierPolicy.supports("-1");
        assert "CBN".equals(CarrierPolicy.profile("-1","46015"));
        var cbn = ConfigPatch.newBundle("61");
        CarrierPolicy.apply(cbn,"CBN",true,false,true,false,null);
        assert ConfigPatch.key(cbn, ConfigPatch.BANDS) == null;
        assert ConfigPatch.key(cbn, ConfigPatch.VOLTE) != null;
        for (String home : new String[]{"45412","45501","46692","44010","310260"}) {
            String profile = CarrierPolicy.profile("1435",home);
            assert "OVERSEAS".equals(profile) && !CarrierPolicy.supports(profile);
        }
        assert "1435".equals(CarrierPolicy.profile("1435","46000"));
        var foreign = ConfigPatch.newBundle("61");
        CarrierPolicy.overseas(foreign);
        assert ConfigPatch.key(foreign,ConfigPatch.NR) != null;
        assert ConfigPatch.key(foreign,ConfigPatch.VOLTE) != null;
        assert ConfigPatch.key(foreign,"vonr_enabled_bool") == null;
        assert ConfigPatch.key(foreign,ConfigPatch.BANDS) == null;
        var saved = foreign.getDocumentElement().cloneNode(true);
        CarrierPolicy.overseas(foreign);
        assert saved.isEqualNode(foreign.getDocumentElement());
        assert CarrierPolicy.notApplied("已符合", "false");
        assert CarrierPolicy.notApplied("已写入", "false");
        assert !CarrierPolicy.notApplied("已符合", "true");
        assert !CarrierPolicy.notApplied("已符合", null);
        assert !CarrierPolicy.notApplied("未写入", "false");
        System.out.println("PASS: carrier policy, repeat no-op, video default, region preservation and 4G/LTE");
    }
}
