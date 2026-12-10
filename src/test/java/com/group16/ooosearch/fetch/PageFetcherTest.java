package com.group16.ooosearch.fetch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PageFetcherTest {

    @TempDir
    Path tempDir;

    @Test
    void remembersFailedUrlAndFailsFastTheSecondTime() {
        PageFetcher fetcher = new PageFetcher(new PageCache(tempDir), 0, 2000);
        String dead = "http://unreachable.invalid/page";

        assertThrows(IOException.class, () -> fetcher.fetchText(dead));
        long start = System.nanoTime();
        IOException second = assertThrows(IOException.class, () -> fetcher.fetchText(dead));
        long millis = (System.nanoTime() - start) / 1_000_000;

        assertTrue(second.getMessage().contains("最近抓取失敗過"), second.getMessage());
        assertTrue(millis < 100, "第二次應該直接失敗，實際花了 " + millis + " ms");
    }

    @Test
    void cachedPageWinsOverRememberedFailure() throws IOException {
        PageCache cache = new PageCache(tempDir);
        PageFetcher fetcher = new PageFetcher(cache, 0, 2000);
        String url = "http://unreachable.invalid/later";

        assertThrows(IOException.class, () -> fetcher.fetchText(url));
        cache.put(url, "<p>OOO</p>");

        assertEquals("<p>OOO</p>", fetcher.fetchText(url));
    }
}
