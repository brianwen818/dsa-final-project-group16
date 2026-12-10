package com.group16.ooosearch.model;

import java.util.List;
import java.util.Locale;

/**
 * 段落來源的品質權重（2026-12-10）：挑「最相關的回答」與聯想段落時使用，不影響網站本身的排名。
 *
 * <p>實測 14 個日常詞時，公仔商品頁、文件套商品頁、二手拍、線上看網站幾乎對每個詞都能字面配對到一句話
 * （「書包沉重的學生」），排在最前面卻沒有內容。所以百科類網站的段落優先，商品與影音頁降權。
 */
public final class SourceQuality {
    /** 百科、維基類網站。 */
    static final List<String> ENCYCLOPEDIA = List.of("wikipedia.org", "fandom.com", "moegirl", "huijiwiki.com",
            "baike.baidu.com", "baike.com", "wiki", "atwiki.jp");
    /** 商品、拍賣、影音網站（網址或標題含這些字）。 */
    static final List<String> COMMERCE = List.of("figuarts", "mercari", "shopee", "momoshop", "pchome", "amazon.",
            "ruten", "rakuten", "yahoo.com/item", "tw.bid", "buy.", "shop", "store", "商品", "價格", "售價", "購買",
            "文件套", "線上看", "在线观看", "全集", "youtube.com", "bilibili.com", "momovod", "owldrama", "gimy", "dailymotion");

    private SourceQuality() {
    }

    /** 1.0 = 百科類；0.3 = 商品或影音頁；其他 0.7。 */
    public static double weight(String url, String title) {
        String u = url == null ? "" : url.toLowerCase(Locale.ROOT);
        String t = title == null ? "" : title.toLowerCase(Locale.ROOT);
        for (String c : COMMERCE) {
            if (u.contains(c) || t.contains(c)) {
                return 0.3;
            }
        }
        for (String e : ENCYCLOPEDIA) {
            if (u.contains(e)) {
                return 1.0;
            }
        }
        return 0.7;
    }

    /** 其他假面騎士作品的名稱（段落只談這些、沒提到 OOO 時，不當「最相關的回答」）。 */
    static final List<String> OTHER_SERIES = List.of("假面騎士W", "Fourze", "Decade", "電王", "鎧武", "Wizard", "Drive",
            "Ghost", "Ex-Aid", "Build", "Zi-O", "Saber", "Revice", "Geats", "Gotchard", "Gavv", "ロイミュード", "Roidmude");
    static final List<String> OOO_FORMS = List.of("ooo", "オーズ", "歐茲", "欧兹", "幪面超人");

    /** 段落提到其他作品，卻沒有提到 OOO（例如表格中 Drive 的「病毒程式」那一列）。 */
    public static boolean aboutOtherSeriesOnly(String text) {
        String t = text.toLowerCase(Locale.ROOT);
        boolean other = OTHER_SERIES.stream().anyMatch(s -> t.contains(s.toLowerCase(Locale.ROOT)));
        return other && OOO_FORMS.stream().noneMatch(t::contains);
    }

    /** 是否為商品或影音頁（權重 0.3）。 */
    public static boolean isCommerce(Passage p) {
        return weight(p.pageUrl(), p.pageTitle()) < 0.5;
    }

    /** 段落分數乘上來源權重。 */
    public static double weighted(Passage p) {
        return p.score() * weight(p.pageUrl(), p.pageTitle());
    }
}
