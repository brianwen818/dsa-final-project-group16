package com.group16.ooosearch.search;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.group16.ooosearch.engine.RealSearchEngine;
import com.group16.ooosearch.engine.SearchResponse;
import com.group16.ooosearch.fetch.PageCache;
import com.group16.ooosearch.fetch.PageFetcher;
import com.group16.ooosearch.model.Keyword;
import com.group16.ooosearch.model.KeywordList;
import com.group16.ooosearch.semantic.SemanticKeywordExpander;

/** 搜不到時改找聯想詞：Wikidata 回應預先放進快取，不連網。 */
class RelatedTermsTest {
    private static final String API = RelatedTerms.API;

    @TempDir
    Path dir;

    private PageCache cache;

    @BeforeEach
    void setUp() {
        cache = new PageCache(dir.resolve("cache"));
    }

    private static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }

    private static String claim(String id) {
        return "{\"rank\":\"normal\",\"mainsnak\":{\"datavalue\":{\"value\":{\"id\":\"" + id + "\"}}}}";
    }

    /** 「歌姬」→ Q1：是一種 人類（太籠統，略過）、職業 歌手 Q2、國籍 日本 Q3、職業 Q4（只有英文名，略過）、類型 Q5（「音樂類型」，略過）。 */
    private void fakeWikidata(String query) throws IOException {
        cache.put(API + "?action=wbsearchentities&format=json&type=item&limit=3&language=zh&uselang=zh&search=" + enc(query),
                "{\"search\":[{\"id\":\"Q1\",\"match\":{\"text\":\"" + query + "\"}}]}");
        cache.put(API + "?action=wbgetentities&format=json&props=claims|labels&languages=" + enc("zh-tw|zh-hant|zh|en")
                + "&ids=Q1", "{\"entities\":{\"Q1\":{\"labels\":{\"zh-tw\":{\"value\":\"歌姬\"}},\"claims\":{"
                + "\"P31\":[" + claim("Q5") + "],\"P106\":[" + claim("Q2") + "," + claim("Q4") + "],"
                + "\"P27\":[" + claim("Q3") + "],\"P136\":[" + claim("Q6") + "]}}}}");
        cache.put(API + "?action=wbgetentities&format=json&props=labels|aliases&languages="
                + enc("zh-tw|zh-hant|zh|zh-hans|en") + "&ids=" + enc("Q2|Q4|Q6|Q3"),
                "{\"entities\":{"
                + "\"Q2\":{\"labels\":{\"zh-tw\":{\"value\":\"歌手\"},\"en\":{\"value\":\"singer\"}},"
                + "\"aliases\":{\"zh\":[{\"value\":\"歌星\"},{\"value\":\"演唱家\"}],\"en\":[{\"value\":\"pop\"}]}},"
                + "\"Q4\":{\"labels\":{\"en\":{\"value\":\"finished good\"}}},"
                + "\"Q3\":{\"labels\":{\"zh-tw\":{\"value\":\"日本\"},\"en\":{\"value\":\"Japan\"}}},"
                + "\"Q6\":{\"labels\":{\"zh-tw\":{\"value\":\"音樂類型\"}}}}}");
    }

    @Test
    void relatedTermsFollowPropertyOrderAndSkipGenericOrEnglishOnlyItems() throws IOException {
        fakeWikidata("歌姬");
        List<RelatedTerms.Term> terms = new RelatedTerms(new PageFetcher(cache, 0, 100)).lookup("歌姬");
        assertEquals(List.of("歌手", "日本"), terms.stream().map(RelatedTerms.Term::label).toList());
        assertTrue(terms.get(0).reason().contains("職業"));
        assertTrue(terms.get(0).forms().containsAll(List.of("singer", "演唱家")));
        assertFalse(terms.get(0).forms().contains("歌星")); // 中文別名至少 3 個字
        assertFalse(terms.get(0).forms().contains("pop"));  // 英文別名至少 5 個字母
    }

    @Test
    void searchThatFindsNothingAnswersWithRelatedTermsInsteadOfDesire() throws IOException {
        fakeWikidata("歌姬");
        String site = "https://site.test/";
        cache.put(site + "song", "<html><head><title>假面騎士OOO</title></head><body>"
                + "<h2 id=\"m\">主題曲</h2><p>假面騎士OOO 的主題曲由 singer 大黑摩季演唱。</p>"
                + "<h2 id=\"d\">慾望</h2><p>貪婪從人的慾望誕生。</p></body></html>");
        KeywordList keywords = new KeywordList(List.of(new Keyword("假面騎士OOO", 5, List.of("OOO")),
                new Keyword("貪婪", 4.3), new Keyword("慾望", 3.8)));
        Path synonyms = dir.resolve("syn.txt");
        Files.writeString(synonyms, "", StandardCharsets.UTF_8);
        PageFetcher fetcher = new PageFetcher(cache, 0, 100);
        RealSearchEngine engine = new RealSearchEngine(fetcher, (q, limit) -> List.of(),
                List.of((q, limit) -> List.of(site + "song")), keywords, synonyms,
                new SemanticKeywordExpander(Path.of("data", "stopwords.txt"), null, keywords), q -> List.of())
                .withRelatedTerms(new RelatedTerms(fetcher));

        SearchResponse response = engine.search("歌姬");
        assertNull(response.getFailure()); // 有聯想結果就算有回答，不放必殺技
        assertTrue(response.getRelatedNote().contains("聯想"), response.getRelatedNote());
        SearchResponse.RelatedGroup group = response.getRelatedGroups().get(0);
        assertEquals("歌手", group.term());
        assertTrue(group.passages().get(0).text().contains("singer")); // 拆字「歌」找不到，改由聯想詞「歌手」的英文寫法找到
        assertNull(response.getBridgeNote()); // 不再落到「慾望」
    }

    private RealSearchEngine bookEngine(boolean withAssociations) throws IOException {
        String site = "https://site.test/";
        cache.put(site + "goto", "<html><head><title>假面騎士OOO</title></head><body>"
                + "<p>後藤非常喜歡研究說明書，後來成為假面騎士OOO 的夥伴。</p>"
                + "<p>假面騎士OOO 的主題曲由 singer 大黑摩季演唱。</p></body></html>");
        KeywordList keywords = new KeywordList(List.of(new Keyword("假面騎士OOO", 5, List.of("OOO"))));
        Path synonyms = dir.resolve("syn.txt");
        Files.writeString(synonyms, "", StandardCharsets.UTF_8);
        PageFetcher fetcher = new PageFetcher(cache, 0, 100);
        RealSearchEngine engine = new RealSearchEngine(fetcher, (q, limit) -> List.of(),
                List.of((q, limit) -> List.of(site + "goto")), keywords, synonyms,
                new SemanticKeywordExpander(Path.of("data", "stopwords.txt"), null, keywords), q -> List.of());
        return withAssociations ? engine.withRelatedTerms(new RelatedTerms(fetcher)) : engine;
    }

    @Test
    void singleCharactersAreUsedOnlyWhenNothingElseIsFound() throws IOException {
        // 沒有聯想詞：只剩拆成單字的「書」→ 說明書
        SearchResponse alone = bookEngine(false).search("書包");
        assertEquals(List.of("書"), alone.getRelatedGroups().stream().map(SearchResponse.RelatedGroup::term).toList());

        // 有聯想詞找得到東西：不顯示單字
        fakeWikidata("書包");
        SearchResponse withAssociation = bookEngine(true).search("書包");
        List<String> terms = withAssociation.getRelatedGroups().stream().map(SearchResponse.RelatedGroup::term).toList();
        assertTrue(terms.contains("歌手"), terms.toString());
        assertFalse(terms.contains("書"), terms.toString());
    }
}
