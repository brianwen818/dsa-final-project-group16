package com.group16.ooosearch.search;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.group16.ooosearch.model.KeywordList;
import com.group16.ooosearch.model.SourceQuality;

/** 用 14 個日常詞實測後加上的規則（2026-12-10）。 */
class FourteenWordsRulesTest {

    @Test
    void shortChineseSuggestionsNeedTheSameFirstCharacter() throws IOException {
        KeywordList keywords = KeywordList.fromFile(Path.of("data", "keywords.txt"));
        Path synonyms = Path.of("data", "query-synonyms.txt");
        assertFalse(QueryScope.analyze("資結", List.of(), synonyms, keywords).suggestions().contains("結局"));
        assertTrue(QueryScope.analyze("烏伐", List.of(), synonyms, keywords).suggestions().contains("烏霸"));
    }

    @Test
    void encyclopediasBeatShopsAndVideoSites() {
        assertEquals(1.0, SourceQuality.weight("https://zh.wikipedia.org/wiki/x", "假面騎士OOO"));
        assertEquals(1.0, SourceQuality.weight("https://zh.moegirl.org.cn/x", "假面骑士OOO"));
        assertEquals(0.3, SourceQuality.weight("https://example.com/item/1", "S.H.Figuarts 假面騎士OOO"));
        assertEquals(0.3, SourceQuality.weight("https://example.com/a4", "假面騎士OOO - A4文件套"));
        assertEquals(0.3, SourceQuality.weight("https://www.owldrama.com/anime/x", "假面騎士OOO 全48集線上看"));
        assertEquals(0.7, SourceQuality.weight("https://blog.example.com/post", "OOO 心得"));
    }

    @Test
    void longLabelsAlsoMatchTheirHeadNoun() {
        assertEquals("大學", RelatedTerms.headNoun("國立大學"));
        assertEquals("科技", RelatedTerms.headNoun("資訊科技"));
        assertNull(RelatedTerms.headNoun("美國"));      // 太短
        assertNull(RelatedTerms.headNoun("singer"));    // 不是中文
    }

    @Test
    void taiwaneseAbbreviationsExpand() {
        assertEquals("資料結構", RelatedTerms.ABBREVIATIONS.get("資結"));
        assertEquals("便利商店", RelatedTerms.ABBREVIATIONS.get("超商"));
    }

    @Test
    void passagesOnlyAboutOtherSeriesAreNotBestAnswers() {
        assertTrue(SourceQuality.aboutOtherSeriesOnly("Drive ロイミュード Roidmude 欲望、擬態人類 病毒程式"));
        assertFalse(SourceQuality.aboutOtherSeriesOnly("OOO 與 Fourze 的 Movie大戰 主題曲"));
        assertFalse(SourceQuality.aboutOtherSeriesOnly("安卡最喜歡冰棒"));
    }

    @Test
    void wordsAreSplitIntoPartsAndTwoCharacterWordsIntoUsefulCharacters() {
        assertEquals(List.of("便利", "商店"), RelatedTerms.parts("便利商店")); // jieba 切不開 → 對半
        assertEquals(List.of("雞肉", "本家"), RelatedTerms.parts("雞肉本家")); // jieba 切得開
        assertEquals(List.of("廁所"), RelatedTerms.parts("上廁所"));           // 「上」是單字，丟掉
        assertEquals(List.of("桌"), RelatedTerms.parts("桌子"));               // 「子」到處都有，丟掉
        assertEquals(List.of("書", "包"), RelatedTerms.parts("書包"));
        assertTrue(RelatedTerms.parts("Taylor Swift").isEmpty());             // 英文不拆字母
        assertTrue(RelatedTerms.parts("的了").isEmpty());
    }
}
