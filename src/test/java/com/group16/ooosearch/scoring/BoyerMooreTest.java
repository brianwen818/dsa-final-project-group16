package com.group16.ooosearch.scoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.Map;
import java.util.Random;

import org.junit.jupiter.api.Test;

import com.group16.ooosearch.model.Keyword;
import com.group16.ooosearch.model.KeywordList;

class BoyerMooreTest {

    @Test
    void lastOccurrenceTableMatchesTheLectureExample() {
        BoyerMoore bm = new BoyerMoore("abacab");
        assertEquals(4, bm.last('a'));
        assertEquals(5, bm.last('b'));
        assertEquals(3, bm.last('c'));
        assertEquals(-1, bm.last('d'));
    }

    @Test
    void findsTheSamePositionsAsIndexOf() {
        Random random = new Random(16);
        String alphabet = "ab假面騎士O";
        for (int round = 0; round < 2000; round++) {
            String text = randomString(random, alphabet, random.nextInt(40));
            String pattern = randomString(random, alphabet, 1 + random.nextInt(4));
            int from = random.nextInt(text.length() + 2) - 1;
            assertEquals(text.indexOf(pattern, from), new BoyerMoore(pattern).indexIn(text, from),
                    () -> "text=" + text + " pattern=" + pattern + " from=" + from);
        }
    }

    @Test
    void worstCaseFromTheLectureStillWorks() {
        String text = "a".repeat(30) + "b";
        assertEquals(28, new BoyerMoore("aab").indexIn(text, 0));
    }

    @Test
    void emptyPatternIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> new BoyerMoore(""));
    }

    @Test
    void accentedLettersCountAsPartOfAWord() {
        WordCounter counter = new WordCounter(new KeywordList(List.of(new Keyword("café", 1))));
        Map<String, Integer> counts = counter.count("café cafés 的café。");
        assertEquals(2, counts.get("café")); // cafés 不算
        WordCounter chat = new WordCounter(new KeywordList(List.of(new Keyword("chat", 1))));
        assertEquals(0, chat.count("château").get("chat"));
    }

    private static String randomString(Random random, String alphabet, int length) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < length; i++) {
            sb.append(alphabet.charAt(random.nextInt(alphabet.length())));
        }
        return sb.toString();
    }
}
