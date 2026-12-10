package com.group16.ooosearch.search;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.group16.ooosearch.model.Keyword;
import com.group16.ooosearch.model.KeywordList;

class QueryScopeTest {

    private final Keyword topic = new Keyword("假面騎士OOO", 5, List.of("OOO", "オーズ"));

    @Test
    void synonymLineIsFoundByAnyForm(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("query-synonyms.txt");
        Files.writeString(file, "# 註解\n貓咪 | 貓, 猫, Cat\n", StandardCharsets.UTF_8);

        assertEquals(List.of("貓咪", "貓", "猫", "Cat"), QueryScope.queryKeyword("貓咪", file).getForms());
        assertEquals(List.of("cat", "貓咪", "貓", "猫"), QueryScope.queryKeyword("cat", file).getForms());
        assertEquals(List.of("火野映司"), QueryScope.queryKeyword("火野映司", file).getForms());
    }

    @Test
    void queryThatIsAnOooKeywordReusesItsForms() throws IOException {
        KeywordList keywords = new KeywordList(List.of(
                new Keyword("核心硬幣", 4.5, List.of("コアメダル", "核心硬币")),
                new Keyword("安卡拉", 0)));

        assertEquals(List.of("核心硬幣", "コアメダル", "核心硬币"),
                QueryScope.queryKeyword("核心硬幣", Path.of("no-such-file.txt"), keywords).getForms());
        assertEquals(List.of("安卡拉"),
                QueryScope.queryKeyword("安卡拉", Path.of("no-such-file.txt"), keywords).getForms());
    }

    @Test
    void exclusionsAreSeparatedFromForms(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("query-synonyms.txt");
        Files.writeString(file, "貓咪 | 貓, 猫 | !熊貓, !貓頭鷹\n", StandardCharsets.UTF_8);

        assertEquals(List.of("貓", "貓咪", "猫"), QueryScope.queryKeyword("貓", file).getForms());
        assertEquals(List.of("熊貓", "貓頭鷹"),
                QueryScope.queryExclusions("貓咪", file).stream().map(Keyword::getName).toList());
        assertEquals(0.0, QueryScope.queryExclusions("貓咪", file).get(0).getWeight());
        assertEquals(List.of(), QueryScope.queryExclusions("熊貓", file)); // 排除詞本身不會比對到這一行
    }

    @Test
    void missingSynonymFileUsesQueryOnly() throws IOException {
        assertEquals(List.of("貓咪"), QueryScope.queryKeyword(" 貓咪 ", Path.of("no-such-file.txt")).getForms());
    }

    @Test
    void scopedQueriesAppendTopicUnlessAlreadyMentioned() {
        Keyword cat = new Keyword("貓咪", 1, List.of("貓", "猫"));
        assertEquals(List.of("貓咪 假面騎士OOO", "貓 假面騎士OOO"), QueryScope.scopedQueries(cat, topic, 2));

        Keyword ending = new Keyword("ooo 結局", 1);
        assertEquals(List.of("ooo 結局"), QueryScope.scopedQueries(ending, topic, 2));
    }

    @Test
    void franchiseScopeAppendsKamenRiderInstead() {
        Keyword cat = new Keyword("貓咪", 1, List.of("貓"));
        Keyword franchise = new Keyword(QueryScope.FRANCHISE, 3, List.of("Kamen Rider"));
        assertEquals(List.of("貓咪 假面騎士", "貓 假面騎士"),
                QueryScope.scopedQueries(cat, franchise, 2, QueryScope.FRANCHISE));
        assertEquals("假面騎士電王 火車", QueryScope.scoped("假面騎士電王 火車", franchise, QueryScope.FRANCHISE));
    }

    @Test
    void foreignQueryIsSearchedByItsChineseOrJapaneseFormsFirst() {
        Keyword chat = new Keyword("chat", 1, List.of("cat", "貓", "ネコ"));
        assertEquals(List.of("貓 假面騎士OOO", "ネコ 假面騎士OOO"), QueryScope.scopedQueries(chat, topic, 2));
    }

    @Test
    void translationsPullInSynonymLinesAndExclusions(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("query-synonyms.txt");
        Files.writeString(file, "貓咪 | 貓, 猫 | !熊貓, !貓頭鷹\n", StandardCharsets.UTF_8);

        // 法文 chat 翻成「貓」「ネコ」後，「貓」對到同義詞表「貓咪」那一行
        assertEquals(List.of("chat", "貓", "ネコ", "貓咪", "猫"),
                QueryScope.queryKeyword("chat", List.of("貓", "ネコ"), file, new KeywordList()).getForms());
        assertEquals(List.of("熊貓", "貓頭鷹"),
                QueryScope.queryExclusions("chat", List.of("貓", "ネコ"), file).stream().map(Keyword::getName).toList());
    }

    @Test
    void translationsPullInOooKeywordForms() throws IOException {
        KeywordList keywords = new KeywordList(List.of(new Keyword("核心硬幣", 4.5, List.of("コアメダル"))));
        assertEquals(List.of("Médaille", "核心硬幣", "コアメダル"),
                QueryScope.queryKeyword("Médaille", List.of("核心硬幣"), Path.of("no-such-file.txt"), keywords)
                        .getForms());
    }
}
