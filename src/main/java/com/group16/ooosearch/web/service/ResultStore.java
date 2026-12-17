package com.group16.ooosearch.web.service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.time.Instant;
import java.util.function.Predicate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.group16.ooosearch.web.dto.SearchApiModels.SearchResponseDto;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 把首頁卡片的搜尋結果存到硬碟，網站重開後讀回記憶體快取（2026-12-17）。
 *
 * <p>搜尋結果原本只在記憶體（{@link SearchService} 的 LRU），網站一重開就沒了，首頁卡片都要重搜。
 * 現在首頁卡片（「試試看」與組合卡片）搜完、而且完整（不是時間到的部分結果）時寫一個檔案：
 * <pre>
 * data/result-cache/&lt;key 的 SHA-256&gt;.json   { "version": 1, "key": "...", "savedAt": 毫秒, "response": { ... } }
 * </pre>
 * 存哪些、多久要重搜由 {@link SearchService} 決定（{@link SearchService#CARD_MAX_AGE}）；這個類別只負責讀寫檔案。
 *
 * <p>搜尋或計分的做法改了、想讓舊結果失效時：刪掉 {@code data/result-cache/}，或把 {@link #VERSION} 加 1
 * （版本不同的檔案讀取時略過並刪除）。讀寫失敗只記在 log，不影響搜尋。
 */
public class ResultStore {
    private static final Logger log = LoggerFactory.getLogger(ResultStore.class);

    /** 檔案格式與結果內容的版本；搜尋結果的欄位或做法改了就加 1，舊檔案會被略過。 */
    public static final int VERSION = 1;
    public static final Path DEFAULT_DIRECTORY = Path.of("data", "result-cache");

    private final Path directory;
    private final JsonMapper json = JsonMapper.builder().build();

    public ResultStore(Path directory) {
        this.directory = directory;
    }

    public Path directory() {
        return directory;
    }

    /** 存一筆（覆蓋同一個 key 的舊檔）。先寫暫存檔再改名，網站被中途關掉也不會留下寫一半的檔案。 */
    public void save(String key, SearchResponseDto response) {
        try {
            Files.createDirectories(directory);
            Map<String, Object> record = new LinkedHashMap<>();
            record.put("version", VERSION);
            record.put("key", key);
            record.put("savedAt", System.currentTimeMillis());
            record.put("response", response);
            Path target = fileFor(key);
            Path temp = directory.resolve(target.getFileName() + ".tmp");
            Files.writeString(temp, json.writeValueAsString(record), StandardCharsets.UTF_8);
            try {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException | RuntimeException e) {
            log.warn("搜尋結果存檔失敗（{}）：{}", key, e.toString());
        }
    }

    /** 一筆存檔：搜尋結果與存檔時間。 */
    public record Stored(SearchResponseDto response, Instant savedAt) {
    }

    /**
     * 讀回 keep 接受的 key 的存檔（key → 結果與存檔時間）。keep 不接受的 key（例如已經不是首頁卡片的查詢）、
     * 版本不同或讀不出來的檔案會刪掉，資料夾不會一直變大。舊格式沒有 savedAt 時用檔案修改時間。
     */
    public Map<String, Stored> load(Predicate<String> keep) {
        Map<String, Stored> result = new LinkedHashMap<>();
        if (!Files.isDirectory(directory)) {
            return result;
        }
        List<Path> files = new ArrayList<>();
        try (Stream<Path> list = Files.list(directory)) {
            list.filter(p -> p.getFileName().toString().endsWith(".json")).forEach(files::add);
        } catch (IOException e) {
            log.warn("讀取搜尋結果存檔失敗：{}", e.toString());
            return result;
        }
        for (Path file : files) {
            try {
                JsonNode root = json.readTree(Files.readString(file, StandardCharsets.UTF_8));
                String key = root.path("key").asString("");
                if (root.path("version").asInt(-1) != VERSION || key.isEmpty() || !keep.test(key)) {
                    delete(file);
                    continue;
                }
                long millis = root.path("savedAt").asLong(0);
                Instant savedAt = millis > 0 ? Instant.ofEpochMilli(millis) : modified(file).toInstant();
                SearchResponseDto response = json.treeToValue(root.path("response"), SearchResponseDto.class);
                result.put(key, new Stored(response, savedAt));
            } catch (IOException | RuntimeException e) {
                log.warn("略過讀不出來的搜尋結果存檔 {}：{}", file.getFileName(), e.toString());
                delete(file);
            }
        }
        return result;
    }

    Path fileFor(String key) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8));
            return directory.resolve(HexFormat.of().formatHex(hash) + ".json");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static java.nio.file.attribute.FileTime modified(Path file) {
        try {
            return Files.getLastModifiedTime(file);
        } catch (IOException e) {
            return java.nio.file.attribute.FileTime.fromMillis(0);
        }
    }

    private static void delete(Path file) {
        try {
            Files.deleteIfExists(file);
        } catch (IOException ignored) {
        }
    }
}
