package com.group16.ooosearch.web.controller;

import com.group16.ooosearch.web.MediaConfig;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriUtils;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * 列出搜尋動畫影片（給 static/cutscene.js 隨機挑一支播放）。
 * 回傳 {"henshin": [網址…], "kick": [...], "bomb": [...]}；資料夾不存在就是空陣列。
 */
@RestController
public class CutsceneController {

    private static final Pattern VIDEO = Pattern.compile("(?i).+\\.(mp4|webm)");

    private final PathMatchingResourcePatternResolver resolver = new PathMatchingResourcePatternResolver();

    @GetMapping("/api/cutscenes")
    public Map<String, List<String>> list() {
        Map<String, List<String>> result = new TreeMap<>();
        MediaConfig.CUTSCENE_FOLDERS.forEach((kind, folder) -> result.put(kind, videos(kind, folder)));
        return result;
    }

    private List<String> videos(String kind, String folder) {
        List<String> urls = new ArrayList<>();
        try {
            for (Resource r : resolver.getResources("classpath:/" + folder + "*")) {
                String name = r.getFilename();
                if (name != null && VIDEO.matcher(name).matches()) {
                    urls.add("/cutscene/" + kind + "/" + UriUtils.encodePathSegment(name, StandardCharsets.UTF_8));
                }
            }
        } catch (IOException e) {
            return List.of(); // 資料夾不存在：這種動畫就不播
        }
        urls.sort(null);
        return urls;
    }
}
