package com.group16.ooosearch.search;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 把「沒有文字」但其實和 OOO 有關的輸入接到 OOO 的概念上（2026-12-10 新增），而不是直接放必殺技。
 *
 * <ol>
 *   <li><b>Emoji</b>：用 HashMap 把 emoji 換成中文詞（🐱→貓咪、🦅→鷹、🍦→冰棒）。OOO 的核心硬幣都是動物，
 *       三個 emoji 剛好湊成一組聯組時直接換成聯組名稱（🦅🐯🦗→塔托巴組合）。</li>
 *   <li><b>數字</b>：1–48 視為集數（13 → 第13話，網頁上寫成「第13話」或「第13集」）。</li>
 *   <li><b>長得像的字</b>：0OO、O O O、〇〇〇、西里爾字母 ООО → OOO。</li>
 * </ol>
 * 橋接後的查詢照常搜尋；網頁上會說明「把 🐱 理解為 貓咪」，不假裝是使用者原本的字。
 */
public final class QueryBridge {
    public static final int EPISODES = 48;

    /** 橋接結果：changed 為 false 時 query 就是原查詢。 */
    public record Result(String query, boolean changed, String note) {
    }

    private static final Map<String, String> EMOJI = new HashMap<>();
    /** 聯組：三種動物（任意順序）→ 聯組名稱（關鍵字表中的寫法）。 */
    private static final Map<Set<String>, String> COMBOS = new HashMap<>();

    static {
        // 貓系（黃）
        for (String e : List.of("🐱", "🐈", "😺", "😸", "🐈‍⬛")) EMOJI.put(e, "貓咪");
        EMOJI.put("🦁", "獅子");
        EMOJI.put("🐯", "老虎");
        EMOJI.put("🐅", "老虎");
        EMOJI.put("🐆", "獵豹");
        // 鳥系（紅）
        EMOJI.put("🦅", "鷹");
        EMOJI.put("🦚", "孔雀");
        EMOJI.put("🐦", "鳥");
        EMOJI.put("🐤", "鳥");
        EMOJI.put("🕊", "鳥");
        EMOJI.put("🦜", "鳥");
        // 昆蟲系（綠）
        EMOJI.put("🦗", "蝗蟲");
        EMOJI.put("🪲", "鍬形蟲");
        EMOJI.put("🐞", "鍬形蟲");
        EMOJI.put("🐛", "昆蟲");
        // 重量系（灰）
        EMOJI.put("🦏", "犀牛");
        EMOJI.put("🦍", "大猩猩");
        EMOJI.put("🐘", "大象");
        // 水棲系（藍）
        EMOJI.put("🐳", "虎鯨");
        EMOJI.put("🐋", "虎鯨");
        EMOJI.put("🐙", "章魚");
        // 恐龍系（紫）
        EMOJI.put("🦖", "暴龍");
        EMOJI.put("🦕", "恐龍");
        // 劇中物件與角色
        for (String e : List.of("🍦", "🍨", "🧊", "🍧")) EMOJI.put(e, "冰棒");   // 安卡最喜歡冰棒
        for (String e : List.of("🪙", "💰", "🥇", "🏅")) EMOJI.put(e, "核心硬幣");
        for (String e : List.of("🎂", "🎉", "🥳")) EMOJI.put(e, "鴻上基金會"); // 會長的「Happy Birthday!」
        EMOJI.put("🩲", "火野映司");                                            // 映司的明日內褲
        EMOJI.put("🖐", "安卡");                                                // 只剩右手的安卡
        EMOJI.put("✋", "安卡");
        EMOJI.put("🤚", "安卡");
        EMOJI.put("👑", "OOO");                                                // 800 年前的王
        EMOJI.put("🍴", "多國料理店");
        EMOJI.put("🍽", "多國料理店");

        COMBOS.put(Set.of("鷹", "老虎", "蝗蟲"), "塔托巴組合");
        COMBOS.put(Set.of("獅子", "老虎", "獵豹"), "獅虎豹組合");
        COMBOS.put(Set.of("鷹", "孔雀", "鳥"), "鷹雀鷲組合");
        COMBOS.put(Set.of("鍬形蟲", "昆蟲", "蝗蟲"), "鍬螳蝗組合");
        COMBOS.put(Set.of("犀牛", "大猩猩", "大象"), "犀猩象組合");
        COMBOS.put(Set.of("虎鯨", "章魚"), "鯨鰻章組合");
        COMBOS.put(Set.of("暴龍", "恐龍"), "翼角暴組合");
    }

    /**
     * 類別橋接表：和 OOO 沒有直接關係、但劇中有對應的東西（2026-12-10）。只收能在劇中資料查證的對應：
     * 罐頭小機械（カンドロイド）、一般硬幣（セルメダル）、多國料理店（クスクシエ）見 data/keywords.txt 與快取的維基頁；
     * 會長的「Happy Birthday!」、映司的內褲與旅行、安卡的冰棒見 evaluation/questions.csv 的參考答案；
     * 第 13 話標題「暹羅貓與壓力與天才外科醫」見快取的集數頁。
     */
    record Category(String target, String reason) {
    }

    private static final Map<String, Category> CATEGORIES = new HashMap<>();

    private static void category(Category c, String... words) {
        for (String w : words) {
            CATEGORIES.put(w.toLowerCase(java.util.Locale.ROOT), c);
        }
    }

    static {
        category(new Category("罐頭小機械", "OOO 裡的科技小道具是鴻上基金會的罐頭小機械（Candroid）"),
                "手機", "電話", "智慧型手機", "機器人", "科技", "電腦", "平板", "ai", "人工智慧", "robot", "phone",
                "smartphone", "computer", "technology", "gadget");
        category(new Category("一般硬幣", "劇中最像錢的東西是一般硬幣（Cell Medal）"),
                "錢", "金錢", "股票", "投資", "台積電", "銀行", "薪水", "存款", "比特幣", "money", "stock", "stocks",
                "bank", "cash", "bitcoin", "salary");
        category(new Category("多國料理店", "主角們打工、聚在一起的地方是多國料理店（Cous Coussier）"),
                "食物", "美食", "餐廳", "料理", "晚餐", "午餐", "早餐", "food", "restaurant", "dinner", "lunch");
        category(new Category("鴻上光生", "鴻上會長的口頭禪是「Happy Birthday!」"),
                "生日", "蛋糕", "慶生", "birthday", "cake");
        category(new Category("火野映司", "火野映司旅行時只帶一點零錢和一條內褲"),
                "內褲", "旅行", "旅遊", "背包客", "underwear", "travel", "backpacker");
        category(new Category("冰棒", "安卡最喜歡吃冰棒"),
                "冰淇淋", "霜淇淋", "冰品", "ice cream", "dessert", "甜點");
        category(new Category("第13話", "第 13 集的標題是「暹羅貓與壓力與天才外科醫」"),
                "醫生", "外科", "外科醫生", "醫院", "doctor", "surgeon", "hospital");
    }

    /** 類別表中某個詞的說明（例如「主角們打工、聚在一起的地方是多國料理店」）；不在表中時回傳空字串。 */
    public static String categoryReason(String word) {
        Category c = CATEGORIES.get(word.strip().toLowerCase(java.util.Locale.ROOT));
        return c == null ? "" : c.reason();
    }

    /** 類別橋接：查詢（整句）在表中時，回傳要改搜的 OOO 概念與說明。 */
    public static java.util.Optional<Result> category(String query) {
        Category c = CATEGORIES.get(query.strip().toLowerCase(java.util.Locale.ROOT));
        if (c == null) {
            return java.util.Optional.empty();
        }
        return java.util.Optional.of(new Result(c.target(), true,
                "「" + query.strip() + "」和 OOO 沒有直接關係，不過" + c.reason() + "，改為搜尋「" + c.target() + "」"));
    }

    private static final Pattern NUMBER = Pattern.compile("^(?:第\\s*)?(\\d{1,3})\\s*(?:集|話|话|回|ep|episode)?$",
            Pattern.CASE_INSENSITIVE);
    /** 會被看成 O 的字元：數字 0、〇、○、◯、⭕、西里爾與希臘字母 O。 */
    private static final Pattern O_LIKE = Pattern.compile("[0OoＯｏ〇○◯⭕ОоΟο]");

    private QueryBridge() {
    }

    public static Result bridge(String query) {
        String q = query.strip();

        // 長得像 OOO
        String noSpace = q.replaceAll("\\s+", "");
        if (noSpace.codePointCount(0, noSpace.length()) == 3 && O_LIKE.matcher(noSpace).replaceAll("").isEmpty()
                && !q.equals("OOO")) {
            return new Result("OOO", true, "把「" + q + "」理解為「OOO」");
        }

        // 集數
        Matcher number = NUMBER.matcher(q);
        if (number.matches()) {
            int episode = Integer.parseInt(number.group(1));
            if (episode >= 1 && episode <= EPISODES) {
                return new Result("第" + episode + "話", true,
                        "把「" + q + "」理解為《假面騎士OOO》第 " + episode + " 集（全劇共 " + EPISODES + " 集）");
            }
            return new Result(q, false, null);
        }

        // Emoji：逐一取出「字素」（含膚色、ZWJ 組合），能換的就換，其他文字保留
        List<String> words = new ArrayList<>();
        List<String> mapped = new ArrayList<>();
        StringBuilder rest = new StringBuilder();
        java.text.BreakIterator it = java.text.BreakIterator.getCharacterInstance();
        it.setText(q);
        for (int start = it.first(), end = it.next(); end != java.text.BreakIterator.DONE; start = end, end = it.next()) {
            String g = q.substring(start, end);
            String word = EMOJI.get(stripVariation(g));
            if (word != null) {
                if (!words.contains(word)) {
                    words.add(word);
                }
                mapped.add(g + "→" + word);
                rest.append(' ');
            } else {
                rest.append(g);
            }
        }
        if (mapped.isEmpty()) {
            return new Result(q, false, null);
        }
        String combo = COMBOS.get(new HashSet<>(words));
        Set<String> parts = new LinkedHashSet<>();
        if (combo != null) {
            parts.add(combo);
        } else {
            parts.addAll(words);
        }
        String others = rest.toString().replaceAll("[\\p{So}\\p{Sk}\\p{Cf}\\uFE0F]", " ").strip();
        if (!others.isEmpty()) {
            parts.add(others);
        }
        String note = "把 " + String.join("、", mapped) + " 理解為文字"
                + (combo != null ? "，三枚硬幣剛好組成「" + combo + "」" : "");
        return new Result(String.join(" ", parts), true, note);
    }

    /** 去掉 emoji 的變體選擇符（U+FE0F），讓「🕊️」與「🕊」查得到同一個詞。 */
    private static String stripVariation(String g) {
        return g.replace("️", "");
    }
}
