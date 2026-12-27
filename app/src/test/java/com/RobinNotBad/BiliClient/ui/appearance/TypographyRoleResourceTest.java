package com.RobinNotBad.BiliClient.ui.appearance;

import org.junit.Test;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.File;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.*;

/** 公开布局的语义字号契约，独立于当前数值；实际 TextView 和代码创建/绑定见设备测试。 */
public final class TypographyRoleResourceTest {
    private static final String ANDROID = "http://schemas.android.com/apk/res/android";
    private static final String[][] ROWS = {
        {"activity_myspace", "myspaceMenuPinHint", "CardCaption"},
        {"item_menu_setting", "item_name", "CardTitle"},
        {"item_menu_setting", "item_fixed", "CardCaption"},
        {"item_menu_setting", "myspace_pin_remove", "CardCaption"},
        {"item_menu_setting_header", "section_title", "CardTitle"},
        {"item_menu_setting_footer", "footer_text", "CardCaption"},
        {"item_menu_setting_help_restore", "help_restore_text", "SegmentedLabel"},
        {"cell_setting_note", "setting_note_text", "CardCaption"},
        {"item_player_button_guide", "guide_title", "CardTitle"},
        {"item_player_button_guide", "guide_body", "CardCaption"},
        {"cell_setting_choose", "setting_choose_name", "CardTitle"},
        {"cell_setting_choose", "setting_choose_chocola", "Body"},
        {"cell_setting_choose", "setting_choose_vanilla", "Body"},
        {"cell_setting_choose", "setting_choose_desc", "CardCaption"},
        {"cell_setting_input", "setting_input_name", "CardTitle"},
        {"cell_setting_input", "setting_input_edittext", "Body"},
        {"cell_setting_input", "setting_input_desc", "CardCaption"},
        {"cell_setting_pair_input", "setting_pair_name", "CardTitle"},
        {"cell_setting_pair_input", "setting_pair_first", "Body"},
        {"cell_setting_pair_input", "setting_pair_second", "Body"},
        {"cell_setting_pair_input", "setting_pair_desc", "CardCaption"},
        {"cell_setting_switch", "setting_switch", "CardTitle"},
        {"cell_setting_switch", "setting_switch_desc", "CardCaption"},
        {"cell_setting_list_choose", "setting_list_choose_name", "CardTitle"},
        {"cell_setting_list_choose", "setting_list_choose_value", "CardCaption"},
        {"cell_setting_list_choose", "setting_list_choose_desc", "CardCaption"},
        {"cell_group_header", "group_title", "CardTitle"},
        {"cell_group_header", "group_desc", "CardCaption"},
        {"cell_setting_triple_input", "setting_triple_name", "CardTitle"},
        {"cell_setting_triple_input", "setting_triple_first", "Body"},
        {"cell_setting_triple_input", "setting_triple_second", "Body"},
        {"cell_setting_triple_input", "setting_triple_third", "Body"},
        {"cell_setting_triple_input", "setting_triple_desc", "CardCaption"},
        {"item_menu_setting_help", "help_button", "CardTitle"},
        {"cell_setting_nav", "nav_title", "CardTitle"},
        {"cell_setting_nav", "nav_desc", "CardCaption"},
    };

    @Test public void declaredRolesSurviveTheWidgetDefault() throws Exception {
        File res = new File("src/main/res");
        if (!res.isDirectory()) res = new File("app/src/main/res");
        assertTrue("未找到主模块资源", res.isDirectory());
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        File[] variants = res.listFiles((d, n) -> n.equals("layout") || n.startsWith("layout-"));
        assertNotNull(variants);
        // 这里只约束明确声明同一角色、没有专用尺寸的行；显式 style 中的字号也合法。
        // 顶栏、图标、字幕正文、具备单独宽度限制的按钮不靠本白名单猜设计。
        List<String> mismatches = new ArrayList<>();
        for (String[] row : ROWS) {
            int matches = 0;
            for (File variant : variants) {
                File layout = new File(variant, row[0] + ".xml");
                if (!layout.exists()) continue;
                NodeList elements = factory.newDocumentBuilder().parse(layout).getElementsByTagName("*");
                for (int j = 0; j < elements.getLength(); j++) {
                    Element e = (Element) elements.item(j);
                    String id = e.getAttributeNS(ANDROID, "id");
                    if (!id.endsWith("/" + row[1])) continue;
                    matches++;
                    String roleAttr = "?attr/reBiliTextSize" + row[2];
                    String size = e.getAttributeNS(ANDROID, "textSize");
                    String style = e.getAttribute("style");
                    if (size.isEmpty() && style.startsWith("@style/")) {
                        size = sizeInStyle(factory, res, style.substring(7), 0);
                    }
                    if (!roleAttr.equals(size)) mismatches.add(variant.getName() + "/" + row[0] + "#" + row[1] + ": 期望 " + roleAttr + "，实际 " + (size.isEmpty() ? "未显式声明 textSize；textAppearance 的最终字号见设备测试" : size));
                }
            }
            assertTrue("清单中的控件未找到：" + row[0] + "#" + row[1], matches > 0);
        }
        assertTrue(String.join("\n", mismatches), mismatches.isEmpty());
    }

    /** 普通 M3 与经典必须同角色同号，不能只检验 XML 与各自主题的自洽。 */
    @Test public void classicAndM3ShareSemanticTokens() throws Exception {
        File res = new File("src/main/res");
        if (!res.isDirectory()) res = new File("app/src/main/res");
        DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
        f.setNamespaceAware(true);
        NodeList overlays = f.newDocumentBuilder().parse(new File(res, "values/themes_ui_style.xml")).getElementsByTagName("style");
        Element classic = null;
        for (int i = 0; i < overlays.getLength(); i++) {
            Element e = (Element) overlays.item(i);
            if ("ThemeOverlay.ReBili.UiStyle.Classic".equals(e.getAttribute("name"))) classic = e;
        }
        assertNotNull(classic);
        String[] roles = {"PageTitle", "PageClock", "Body", "CardTitle", "CardCaption", "SegmentedLabel"};
        String[] dims = {"text_topbar", "text_topbar", "text_body", "text_subtitle", "text_caption", "text_body"};
        for (String path : new String[]{"values/themes_base.xml", "values-notnight/themes_base.xml"}) {
            NodeList baseStyles = f.newDocumentBuilder().parse(new File(res, path)).getElementsByTagName("style");
            int found = 0;
            for (int i = 0; i < baseStyles.getLength(); i++) {
                Element base = (Element) baseStyles.item(i);
                if (item(base, "reBiliTextSizeCardTitle").isEmpty()) continue;
                found++;
                for (int j = 0; j < roles.length; j++) {
                    String role = "reBiliTextSize" + roles[j];
                    String expect = "@dimen/" + dims[j];
                    assertEquals(path + " " + role, expect, item(base, role));
                    assertEquals("Classic " + role, expect, item(classic, role));
                }
            }
            assertTrue("未找到字号基座 " + path, found > 0);
        }
    }

    private static String item(Element style, String name) {
        NodeList items = style.getElementsByTagName("item");
        for (int i = 0; i < items.getLength(); i++) {
            Element e = (Element) items.item(i);
            if (name.equals(e.getAttribute("name"))) return e.getTextContent().trim();
        }
        return "";
    }

    private static String sizeInStyle(DocumentBuilderFactory f, File res, String name, int depth) throws Exception {
        if (depth > 12 || name.isEmpty()) return "";
        File[] files = new File(res, "values").listFiles((d,n) -> n.endsWith(".xml"));
        assertNotNull(files);
        for (File file : files) {
            NodeList styles = f.newDocumentBuilder().parse(file).getElementsByTagName("style");
            for (int i = 0; i < styles.getLength(); i++) {
                Element style = (Element)styles.item(i);
                if (!name.equals(style.getAttribute("name"))) continue;
                NodeList items = style.getElementsByTagName("item");
                for (int j = 0; j < items.getLength(); j++) {
                    Element item = (Element)items.item(j);
                    if ("android:textSize".equals(item.getAttribute("name"))) return item.getTextContent().trim();
                }
                String parent = style.getAttribute("parent").replace("@style/", "");
                if (parent.isEmpty() && !style.hasAttribute("parent") && name.contains(".")) parent = name.substring(0, name.lastIndexOf('.'));
                return sizeInStyle(f, res, parent, depth + 1);
            }
        }
        return "";
    }
}
