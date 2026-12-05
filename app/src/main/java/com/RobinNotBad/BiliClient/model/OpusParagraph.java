package com.RobinNotBad.BiliClient.model;

import com.RobinNotBad.BiliClient.ui.appearance.ColorScheme;
import static com.RobinNotBad.BiliClient.util.LinkUrlUtil.TYPE_WEB_URL;

import android.graphics.Color;
import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;

import com.RobinNotBad.BiliClient.util.EmoteUtil;
import com.RobinNotBad.BiliClient.util.Logu;
import com.RobinNotBad.BiliClient.util.StringUtil;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class OpusParagraph {
    //这几个是b站的
    public static final int TYPE_TEXT = 1;
    public static final int TYPE_PIC = 2;
    public static final int TYPE_DIVIDER = 3;
    public static final int TYPE_TEXT_BLOCKQUOTE = 4;
    public static final int TYPE_LIST = 5;
    public static final int TYPE_LINK_CARD = 6;   // 链接卡片（可能为投票）
    public static final int TYPE_CODE = 7;        // 代码块（可能是一张高亮截图，见 analyzeCode）
    public static final int TYPE_HEADING = 8;

    //这几个是自定义的
    public static final int TYPE_TEXT_OPUS = 99;
    public static final int TYPE_VIDEO = 100;
    public static final int TYPE_DYNAMIC = 101;
    public static final int TYPE_ARTICLE = 102;
    /**
     * 非投票的链接卡片（活动、商品、专栏、直播、音乐……）。
     *
     * <p>投票卡有现成的 {@code cell_dynamic_vote} 布局，其余卡片没有对应布局，以前适配器直接
     * {@code View.GONE}——正文中间凭空少一块，读者不知道作者插了卡片。现在降级成一行
     * 「[卡片] 标题」文字（内容与跳转地址由 {@link #analyzeLinkCardText} 与 {@link #linkUrl} 提供）。
     */
    public static final int TYPE_LINK_CARD_TEXT = 103;

    public static final int LIST_STYLE_NUMBER = 1;
    public static final int LIST_STYLE_DOT = 2;

    public static int FONT_SIZE_BILI_DEFAULT = 17;

    public int align;
    public int type;
    public Object content;
    public long voteId;   // 投票链接卡片时存 vote_id
    public String linkUrl = "";   // 非投票链接卡片的跳转地址，取不到就是空串
    public String linkTitle = "";   // 非投票链接卡片的标题，适配器拼显示文案时用（见 TYPE_LINK_CARD_TEXT）
    public String linkCardJson = "";   // 非投票链接卡片 card 对象的原始 JSON，交给需要渲染卡片的一方自己解析
    public int listLevel;   // 列表项的层级（0 为顶层），非列表段落恒为 0

    public OpusParagraph() {
    }

    public OpusParagraph(JSONObject para) throws JSONException {
        this.type = para.optInt("para_type");
        this.align = para.optInt("align");
        switch (type) {
            case TYPE_TEXT:
                this.content = analyzeText(para.optJSONObject("text"));
                break;
            case TYPE_TEXT_BLOCKQUOTE:
                this.content = analyzeBlockQuote(para.optJSONObject("blockquote"));
                break;
            case TYPE_HEADING:
                this.content = analyzeText(para.optJSONObject("heading"));
                break;
            case TYPE_PIC:
                this.content = analyzePic(para.optJSONObject("pic"));
                break;
            case TYPE_DIVIDER:
                this.content = analyzeDivider(para.optJSONObject("line"));
                break;
            case TYPE_LIST:
                this.content = analyzeList(para.optJSONObject("list"));
                break;
            case TYPE_TEXT_OPUS:
                this.content = analyzeOpus(para.optJSONArray("data"));
                break;
            case TYPE_LINK_CARD:
                JSONObject linkCard = para.optJSONObject("link_card");
                this.voteId = analyzeLinkCard(linkCard);
                if (voteId != 0) {
                    this.content = "[投票]";
                } else {
                    // 投票卡走卡片布局；其余卡片没有布局可用，退化成一行带标题的文字
                    // （以前适配器直接 View.GONE，正文中间凭空少一块）。真正给用户看的文案由
                    // 适配器按 strings.xml 拼，这里只留标题与一个占位标记，避免空内容被上层丢掉。
                    this.linkTitle = analyzeLinkCardTitle(linkCard);
                    this.content = "[卡片]";
                }
                break;
            case TYPE_CODE:
                this.content = analyzeCode(para.optJSONObject("code"));
                break;
            default:
                // 以前这里直接塞 "[无法识别段落：N]" 给用户看——既不可读也不含内容。
                // B站新增段落类型时通常仍带 text/heading/list 之类已知子对象，先尽量把内容救出来；
                // 实在救不出来就返回空串（OpusApi.analyzeParagraphs 会把空段落丢掉，正文不会多出空行）。
                this.content = analyzeUnknownParagraph(para);
        }
    }

    /**
     * 解析代码块段落（para_type=7）。
     *
     * <p>B站专栏里的代码块有两种形态：正文文字（`code.text`）与「语法高亮截图」（`code.pic.url`）。
     * 截图形态在这里把段落类型改成 {@link #TYPE_PIC} 并返回图片数组，否则段落适配器没有可渲染的内容，
     * 用户只会看到一块空白。字段名以 bilibili-API/docs/opus/features.md 的 para_type=7 为准；
     * 缺字段时返回空串交给上层丢掉，不抛异常（一段代码块认不出来不该让整篇专栏报错）。
     */
    public Object analyzeCode(JSONObject code) {
        if (code == null) return "";
        JSONObject pic = code.optJSONObject("pic");
        if (pic != null) {
            String url = pic.optString("url", "");
            if (!url.isEmpty()) {
                this.type = TYPE_PIC;
                return new String[]{url.startsWith("http") ? url : "http:" + url};
            }
        }
        String text = code.optString("text", "");
        if (text.isEmpty()) text = code.optString("words", "");
        if (text.isEmpty()) text = code.optString("content", "");
        return text;
    }

    /**
     * 未知段落类型的兜底解析：按常见子对象顺序找文字，找不到返回空串。
     *
     * <p>返回空串而不是「[无法识别段落：N]」——占位符对用户没有任何意义，
     * 而丢一段认不出来的段落，比整篇正文被一行方括号英文打断要好。
     */
    public CharSequence analyzeUnknownParagraph(JSONObject para) throws JSONException {
        if (para == null) return "";
        CharSequence text = analyzeText(para.optJSONObject("text"));
        if (text.length() > 0) return text;
        text = analyzeText(para.optJSONObject("heading"));
        if (text.length() > 0) return text;
        text = analyzeBlockQuote(para.optJSONObject("blockquote"));
        if (text.length() > 0) return text;
        // 部分新段落类型把 nodes 直接挂在段落上（或挂在 content 里），analyzeText 都能读
        text = analyzeText(para);
        if (text.length() > 0) return text;
        text = analyzeText(para.optJSONObject("content"));
        if (text.length() > 0) return text;
        String words = para.optString("words", para.optString("word", ""));
        if (!words.isEmpty()) return words;
        CharSequence list = analyzeList(para.optJSONObject("list"));
        if (list.length() > 0) return list;
        JSONObject code = para.optJSONObject("code");
        if (code != null) {
            String codeText = code.optString("text", "");
            if (codeText.isEmpty()) codeText = code.optString("words", "");
            if (!codeText.isEmpty()) return codeText;
        }
        return "";
    }

    public CharSequence analyzeBlockQuote(JSONObject blockquote) throws JSONException {
        if (blockquote == null) return "";
        JSONArray children = blockquote.optJSONArray("children");
        if (children == null) return "";

        SpannableStringBuilder stringBuilder = new SpannableStringBuilder();

        for (int i = 0; i < children.length(); i++) {
            JSONObject child = children.optJSONObject(i);
            if (child == null) break;
            stringBuilder.append(analyzeText(child.optJSONObject("text")));
        }

        // 空 blockquote（children 均为空文本）时 length()==0，旧代码 length()-1 = -1 会让 setSpan 抛越界
        if (stringBuilder.length() > 0) {
            // 引用块底色：正文色 20% 叠加（原写死白 20%，亮色模式下在白底上看不见）
            stringBuilder.setSpan(new BackgroundColorSpan((ColorScheme.INSTANCE.getTEXT_PRIMARY() & 0x00FFFFFF) | 0x33000000),
                    0, stringBuilder.length(),
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }

        return stringBuilder;
    }

    public CharSequence analyzeList(JSONObject list) throws JSONException {
        if (list == null) return "";
        int listStyle = list.optInt("style");

        SpannableStringBuilder stringBuilder = new SpannableStringBuilder();

        JSONArray items = list.optJSONArray("items");
        if (items != null) {
            for (int i = 0; i < items.length(); i++) {
                if (i != 0) stringBuilder.append("\n");
                JSONObject item = items.getJSONObject(i);
                switch (listStyle) {
                    case LIST_STYLE_NUMBER:
                        stringBuilder.append(String.valueOf(item.optInt("order"))).append(". ");
                        break;
                    case LIST_STYLE_DOT:
                        stringBuilder.append("· ");
                        break;
                }
                stringBuilder.append(analyzeText(item));
            }
        }

        JSONArray childrenPrimary = list.optJSONArray("children");
        if (childrenPrimary != null) {
            for (int i = 0; i < childrenPrimary.length(); i++) {
                if (i != 0) stringBuilder.append("\n");
                JSONObject childPrimary = childrenPrimary.optJSONObject(i);
                if (childPrimary == null) break;
                switch (listStyle) {
                    case LIST_STYLE_NUMBER:
                        stringBuilder.append(String.valueOf(childPrimary.optInt("order"))).append(". ");
                        break;
                    case LIST_STYLE_DOT:
                        stringBuilder.append("· ");
                        break;
                }

                JSONArray childrenSecondary = childPrimary.optJSONArray("children");
                if (childrenSecondary != null) {
                    SpannableStringBuilder childBuilder = new SpannableStringBuilder();
                    for (int j = 0; j < childrenSecondary.length(); j++) {
                        JSONObject childSecondary = childrenSecondary.optJSONObject(j);
                        childBuilder.append(analyzeText(childSecondary.optJSONObject("text")));
                    }
                    stringBuilder.append(childBuilder);
                }
            }
        }

        return stringBuilder;
    }

    /**
     * 把 para_type=5 的一段列表拆成「一项一个段落」，交给适配器逐项渲染。
     *
     * <p>旧实现把整张列表塞进同一个 TextView、用换行分行：行距与缩进都没有，换行后第二行回到屏幕
     * 最左边，几项连成一片；{@code items[].level}（子列表层级）更是完全没用上。拆开之后每项独占一个
     * 列表行，适配器按 {@link #listLevel} 挂悬挂缩进。
     *
     * <p>结构认不出来（没有 items/children）时返回空列表，调用方回退到 {@link #analyzeList} 的老表现。
     */
    public static List<OpusParagraph> expandListParagraphs(JSONObject para) {
        if (para == null) return Collections.emptyList();
        JSONObject list = para.optJSONObject("list");
        if (list == null) return Collections.emptyList();
        int listStyle = list.optInt("style");

        List<OpusParagraph> out = new ArrayList<>();
        JSONArray items = list.optJSONArray("items");
        if (items != null) {
            for (int i = 0; i < items.length(); i++) {
                JSONObject item = items.optJSONObject(i);
                if (item == null) continue;
                addListItem(out, item, listStyle, item.optInt("level", 0));
            }
        }

        JSONArray children = list.optJSONArray("children");
        if (children != null) {
            for (int i = 0; i < children.length(); i++) {
                JSONObject child = children.optJSONObject(i);
                if (child == null) continue;
                int level = Math.max(1, child.optInt("level", 1));
                addListItem(out, child, listStyle, level);
                JSONArray grandchildren = child.optJSONArray("children");
                if (grandchildren == null) continue;
                for (int j = 0; j < grandchildren.length(); j++) {
                    JSONObject grandchild = grandchildren.optJSONObject(j);
                    if (grandchild == null) continue;
                    // 孙项的文字挂在它的 text 对象里（与 analyzeList 的老读法一致）
                    addListItem(out, grandchild.optJSONObject("text"), listStyle, level + 1);
                }
            }
        }
        return out;
    }

    private static void addListItem(List<OpusParagraph> out, JSONObject node, int listStyle, int level) {
        if (node == null) return;
        OpusParagraph paragraph = new OpusParagraph();
        paragraph.type = TYPE_LIST;
        paragraph.listLevel = Math.max(0, level);
        try {
            CharSequence body = paragraph.analyzeText(node);
            if (body.length() == 0) return;
            SpannableStringBuilder content =
                    new SpannableStringBuilder(listItemPrefix(listStyle, node.optInt("order")));
            content.append(body);
            paragraph.content = content;
            out.add(paragraph);
        } catch (JSONException e) {
            // 单项解析失败只丢这一项，不让整张列表消失
            Logu.w("OpusParagraph", "列表项解析失败，已跳过：" + e);
        }
    }

    /**
     * 列表项前缀：有序列表用「N. 」，无序列表用「· 」，未知样式不加前缀（与 {@link #analyzeList} 一致）。
     *
     * <p>抽成纯函数是为了能在 JVM 单测里直接断言——构造 SpannableStringBuilder 需要 Android 运行时，
     * 单测里会抛 {@code Stub!}。
     */
    public static String listItemPrefix(int listStyle, int order) {
        switch (listStyle) {
            case LIST_STYLE_NUMBER:
                return order + ". ";
            case LIST_STYLE_DOT:
                return "· ";
            default:
                return "";
        }
    }

    public CharSequence analyzeText(JSONObject text) throws JSONException {
        if (text == null) return "";
        JSONArray nodes = text.optJSONArray("nodes");
        if (nodes == null) return "";

        SpannableStringBuilder stringBuilder = new SpannableStringBuilder();
        for (int i = 0; i < nodes.length(); i++) {
            JSONObject node = nodes.getJSONObject(i);
            switch (node.optString("type")) {
                case "TEXT_NODE_TYPE_WORD":
                    JSONObject word = node.getJSONObject("word");

                    int startPosition = stringBuilder.length();
                    stringBuilder.append(word.optString("words", ""));
                    int endPosition = stringBuilder.length();

                    //粗体斜体，BOLD/ITALIC/BOLD_ITALIC 正好对应 1/2/3 所以可以这样减少判断量？
                    JSONObject style = word.optJSONObject("style");
                    if (style != null) {
                        boolean bold = style.optBoolean("bold");
                        boolean italic = style.optBoolean("italic");
                        int styleInt = (bold ? Typeface.BOLD : 0) + (italic ? Typeface.ITALIC : 0);
                        if (styleInt != 0)
                            stringBuilder.setSpan(new StyleSpan(styleInt), startPosition, endPosition, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    }

                    //字体大小，使用的是相对大小，17号的字体在手表上还是太逆天了
                    //font_size 缺失、0、负数都表示「跟随默认字号」，判定见 fontSizeScale（反馈 #379）
                    float fontScale = fontSizeScale(word.optInt("font_size", FONT_SIZE_BILI_DEFAULT));
                    if (fontScale != 1.0f) {
                        stringBuilder.setSpan(new RelativeSizeSpan(fontScale), startPosition, endPosition, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    }

                    //字体颜色
                    String color = word.optString("color", "#18191c");
                    if (color.startsWith("#") && !color.equals("#18191c")) try {
                        stringBuilder.setSpan(new ForegroundColorSpan(Color.parseColor(color)), startPosition, endPosition, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    } catch (Exception ignored) {
                        Logu.e("color error", color);
                    }

                    break;

                case "TEXT_NODE_TYPE_RICH":
                    // 段落里的富文本节点（EMOJI / AT / TOPIC / WEB …）与整篇 rich_list 走同一套解析，
                    // 两条路径不再各写一份 switch：旧实现只处理 EMOJI/TOPIC，@ 和网页链接在段落里
                    // 退化成不可点纯文本，还留了一个快照里不存在的 RICH_TEXT_NODE_TYPE_RICH 死分支
                    RichTextSegment segment = OpusRichTextParser.parseOne(node.optJSONObject("rich"));
                    if (segment != null) {
                        appendRichSegments(stringBuilder, java.util.Collections.singletonList(segment));
                    }
                    break;
                case "TEXT_NODE_TYPE_FORMULA":
                    // 公式节点（features.md: para_type 文本节点的 formula.latex_content）。
                    // 手表上没法渲染 LaTeX，把源码原样显示——总比正文里留下 "[TEXT_NODE_TYPE_FORMULA]" 强。
                    JSONObject formula = node.optJSONObject("formula");
                    if (formula != null) stringBuilder.append(formula.optString("latex_content", ""));
                    break;
                default:
                    appendUnknownNode(stringBuilder, node);
            }
        }

        return stringBuilder;
    }

    /**
     * B 站 {@code font_size} → 相对当前文本的字号缩放比例。
     *
     * <p>只有「正数且不等于默认 17」才需要缩放：线上真实数据里，整段三万多个字符的正文
     * 可能带着 {@code font_size: 0}（反馈 #379 那条「圆周率」动态），B 站用它表示
     * 「跟随默认字号」。旧实现把它当成「缩放到 0 倍」，于是每个字形的宽高都算成 0，
     * 三万多字符全挤进一行、行高只剩几个像素，正文一个字都看不见。负数同理，没有意义。
     *
     * <p>专栏里的小标题是 {@code font_size: 24}，靠 24/17 ≈ 1.41 倍放大区分，这条不能动。
     *
     * <p>抽成纯静态方法是为了能在 JVM 单测里钉住——{@link RelativeSizeSpan} 与
     * {@code SpannableStringBuilder} 在无 Robolectric 的单测环境里构造不出来。
     */
    public static float fontSizeScale(int fontSize) {
        if (fontSize <= 0 || fontSize == FONT_SIZE_BILI_DEFAULT) return 1.0f;
        return fontSize * 1.0f / FONT_SIZE_BILI_DEFAULT;
    }

    /**
     * 未识别文本节点的兜底：能取到文字就取，取不到就跳过。
     *
     * <p>旧实现在这里 append 节点类型名（`[TEXT_NODE_TYPE_XXX]`），用户看到的是方括号英文，
     * 而节点里其实往往还带着现成的文字（word.words / rich.text）。
     */
    private static void appendUnknownNode(SpannableStringBuilder stringBuilder, JSONObject node) {
        if (node == null) return;
        JSONObject word = node.optJSONObject("word");
        if (word != null) {
            stringBuilder.append(word.optString("words", ""));
            return;
        }
        JSONObject rich = node.optJSONObject("rich");
        if (rich != null) {
            stringBuilder.append(rich.optString("text", ""));
        }
    }

    public String[] analyzePic(JSONObject allJson) throws JSONException {
        if (allJson == null) return new String[0];
        JSONArray picsJson = allJson.optJSONArray("pics");
        if (picsJson == null) return new String[0];
        String[] pics = new String[picsJson.length()];
        for (int i = 0; i < picsJson.length(); i++) {
            String url = picsJson.getJSONObject(i).optString("url");
            pics[i] = url.startsWith("http") ? url : "http:" + url;
        }
        return pics;
    }

    public String[] analyzeDivider(JSONObject allJson) throws JSONException {
        if (allJson == null) return new String[0];
        JSONObject pic = allJson.optJSONObject("pic");   // line.pic 可能为 null（分隔线无图），此时返回空数组，避免中断整篇解析
        if (pic == null) return new String[0];
        String url = pic.optString("url");
        return new String[]{url.startsWith("http") ? url : "http:" + url};
    }

    public CharSequence analyzeOpus(JSONArray rich_list) throws JSONException {
        SpannableStringBuilder stringBuilder = new SpannableStringBuilder();
        appendRichSegments(stringBuilder, OpusRichTextParser.parse(rich_list));
        return stringBuilder;
    }

    /**
     * 把解析好的富文本段落依次追加进 [stringBuilder]，并按种类挂可点击 / 表情 span。
     *
     * 这是两条 Opus 路径（段落 `text.nodes` 与整篇 `rich_list`）**唯一**的渲染实现：
     * 同一种节点在摘要与正文里必须表现一致（调研清单第 2 条）。
     */
    private static void appendRichSegments(SpannableStringBuilder stringBuilder, java.util.List<RichTextSegment> segments) {
        for (RichTextSegment segment : segments) {
            if (segment == null) continue;
            int start = stringBuilder.length();
            stringBuilder.append(segment.text);
            int end = stringBuilder.length();
            switch (segment.kind) {
                case RichTextSegment.KIND_AT:
                    StringUtil.setSingleAt(stringBuilder, new At(segment.atMid, start, end));
                    break;
                case RichTextSegment.KIND_TOPIC:
                    StringUtil.setSingleTopic(stringBuilder, start, end, segment.jumpUrl);
                    break;
                case RichTextSegment.KIND_WEB:
                    // WEB 节点的 text 可能被服务端缩短（text="av1"、jump_url 才是真地址），
                    // 所以把 jump_url 当「真实值」传给 LinkClickableSpan，点击用的是它
                    stringBuilder.setSpan(new StringUtil.LinkClickableSpan(segment.text, TYPE_WEB_URL, segment.jumpUrl),
                            start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    break;
                case RichTextSegment.KIND_EMOJI:
                    if (segment.emojiUrl != null && !segment.emojiUrl.isEmpty()) {
                        EmoteUtil.replaceSingle(stringBuilder, segment.emojiUrl, segment.emojiSize, start, end, 1.0f);
                    }
                    break;
                default:
                    break;
            }
        }
    }


    /**
     * 解析链接卡片段落（para_type=6）
     * 若卡片为投票（LINK_CARD_TYPE_VOTE），返回 vote_id；否则返回 0
     */
    public long analyzeLinkCard(JSONObject linkCard) throws JSONException {
        if (linkCard == null) return 0;
        JSONObject card = linkCard.optJSONObject("card");
        if (card == null) return 0;
        // 原始 JSON 一并留着：公开侧只认得投票卡，其余卡片类型由需要渲染它的一方自己解析
        this.linkCardJson = card.toString();
        String type = card.optString("type");
        // 投票链接卡片：EVA3_VOTE（eva3_vote.info.vote_id）或旧版 VOTE（vote.vote_id）
        JSONObject vote = null;
        if ("LINK_CARD_TYPE_EVA3_VOTE".equals(type)) {
            JSONObject eva3 = card.optJSONObject("eva3_vote");
            if (eva3 != null) vote = eva3.optJSONObject("info");
        } else if ("LINK_CARD_TYPE_VOTE".equals(type)) {
            vote = card.optJSONObject("vote");
        }
        if (vote == null) {
            // 非投票卡：顺手留一个跳转地址给适配器（取不到就是空串，卡片仍然显示标题）
            this.linkUrl = linkCardValue(card, "jump_url", "url");
            return 0;
        }
        return vote.optLong("vote_id", 0);
    }

    /**
     * 非投票链接卡的标题（取不到返回空串）。
     *
     * <p>手表上没有卡片图可画，但「作者在这里插了一张卡片」这件事必须让读者看见——以前适配器对
     * 非投票卡直接 {@code View.GONE}，正文中间凭空少一块，什么提示都没有。
     *
     * <p>字段口径见 bilibili-API/docs/opus/features.md 的 para_type=6：卡片正文散落在
     * {@link #LINK_CARD_PARTS} 列出的各个子对象里，不同卡片类型挂的子对象不同，所以按顺序找第一个
     * 有值的标题。
     */
    public String analyzeLinkCardTitle(JSONObject linkCard) {
        JSONObject card = (linkCard == null) ? null : linkCard.optJSONObject("card");
        if (card == null) return "";
        return linkCardValue(card, "title", "name");
    }

    /**
     * 卡片可能挂正文的子对象（顺序即优先级），取自 para_type=6 的字段清单。
     */
    private static final String[] LINK_CARD_PARTS = {
            "common", "opus", "ugc", "goods", "live", "music", "reserve", "match", "upower_lottery", "item_null"
    };

    /** 在链接卡的各个子对象里按顺序找第一个非空的字段值，找不到返回空串。 */
    private static String linkCardValue(JSONObject card, String... keys) {
        for (String part : LINK_CARD_PARTS) {
            JSONObject sub = card.optJSONObject(part);
            if (sub == null) continue;
            for (String key : keys) {
                String value = sub.optString(key, "");
                if (!value.isEmpty()) return value;
            }
        }
        for (String key : keys) {
            String value = card.optString(key, "");
            if (!value.isEmpty()) return value;
        }
        return "";
    }
}
