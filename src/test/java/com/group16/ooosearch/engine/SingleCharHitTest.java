package com.group16.ooosearch.engine;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** 拆成單字後，只有命中的詞不是常用詞時才算（背景詞頻見 data/background-terms.tsv）。 */
class SingleCharHitTest {

    @Test
    void hitsInsideRareWordsCountAndCommonWordsDoNot() {
        assertTrue(RealSearchEngine.meaningfulSingleCharHit("後藤非常喜歡研究說明書。", "書"));
        assertTrue(RealSearchEngine.meaningfulSingleCharHit("映司的搭檔，硬幣的管理者。", "管"));
        assertFalse(RealSearchEngine.meaningfulSingleCharHit("斧模式能斬碎一切，包括Greeed的Core Medal。", "包"));
        assertFalse(RealSearchEngine.meaningfulSingleCharHit("以圖片資料的形式登場。", "資"));
    }
}
