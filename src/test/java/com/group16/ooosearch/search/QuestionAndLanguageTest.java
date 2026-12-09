package com.group16.ooosearch.search;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.group16.ooosearch.model.KeywordList;
import com.group16.ooosearch.search.QueryScope.Language;

/** 中英文判斷與問句拆詞，使用真正的 data/keywords.txt 與 data/query-synonyms.txt。 */
class QuestionAndLanguageTest {
    private static final Path SYNONYMS = Path.of("data", "query-synonyms.txt");
    private static KeywordList keywords;
    private static Set<String> known;

    @BeforeAll
    static void load() throws IOException {
        keywords = KeywordList.fromFile(Path.of("data", "keywords.txt"));
        known = QueryScope.knownForms(SYNONYMS, keywords);
    }

    private static Language lang(String q) throws IOException {
        return QueryScope.language(q, SYNONYMS, keywords);
    }

    @Test
    void chineseAndEnglishAreSupported() throws IOException {
        assertEquals(Language.SUPPORTED, lang("貓咪"));
        assertEquals(Language.SUPPORTED, lang("核心硬币"));
        assertEquals(Language.SUPPORTED, lang("Who is Ankh?"));
        assertEquals(Language.SUPPORTED, lang("OOO 第13集"));
        assertEquals(Language.SUPPORTED, lang("café"));
    }

    @Test
    void knownJapaneseFormsAreStillSupported() throws IOException {
        assertEquals(Language.SUPPORTED, lang("アンク"));
        assertEquals(Language.SUPPORTED, lang("アンク 結局"));
        assertEquals(Language.SUPPORTED, lang("ネコ")); // 同義詞表「貓咪」那一行
    }

    @Test
    void otherLanguagesAndSymbolsAreRejected() throws IOException {
        assertEquals(Language.OTHER, lang("고양이"));
        assertEquals(Language.OTHER, lang("кошка"));
        assertEquals(Language.OTHER, lang("ねこが好き"));
        assertEquals(Language.OTHER, lang("貓咪 고양이"));
        assertEquals(Language.NO_LETTERS, lang("🐱🐱"));
        assertEquals(Language.NO_LETTERS, lang("!!! ???"));
        assertEquals(Language.NO_LETTERS, lang("2010"));
    }

    @Test
    void questionsAreDetected() {
        assertTrue(QuestionParser.looksLikeQuestion("安卡最後怎麼了？"));
        assertTrue(QuestionParser.looksLikeQuestion("Who is Ankh"));
        assertTrue(QuestionParser.looksLikeQuestion("火野映司為什麼只帶內褲旅行"));
        assertFalse(QuestionParser.looksLikeQuestion("安卡 結局"));
        assertFalse(QuestionParser.looksLikeQuestion("貓咪"));
        assertFalse(QuestionParser.looksLikeQuestion("Ankh ending"));
    }

    @Test
    void chineseQuestionsKeepKnownNamesWhole() {
        List<String> terms = QuestionParser.keyTerms("安卡最後怎麼了？", known);
        assertEquals(List.of("安卡", "最後"), terms);

        List<String> eiji = QuestionParser.keyTerms("火野映司為什麼只帶內褲旅行？", known);
        assertEquals("火野映司", eiji.get(0));
        assertTrue(eiji.contains("內褲") || eiji.stream().anyMatch(t -> t.contains("內褲")), eiji.toString());
        assertFalse(eiji.contains("為什麼"));
    }

    @Test
    void englishQuestionsDropStopwordsAndKeepMultiWordForms() {
        assertEquals(List.of("Ankh"), QuestionParser.keyTerms("Who is Ankh?", known));
        List<String> medal = QuestionParser.keyTerms("What is a Core Medal in Kamen Rider OOO?", known);
        assertTrue(medal.contains("Core Medal"), medal.toString());
        assertTrue(medal.contains("Kamen Rider OOO"), medal.toString());
        assertFalse(medal.contains("is"));
    }

    @Test
    void nothingLeftFallsBackToTheOriginalQuery() {
        assertEquals(List.of("是什麼？"), QuestionParser.keyTerms("是什麼？", known));
    }
}
