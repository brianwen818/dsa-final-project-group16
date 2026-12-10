package com.group16.ooosearch.web;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.Map;

/**
 * 背景音樂、搜尋動畫影片與標題 logo：把 src/main/resources/ 底下的素材資料夾開放給網頁使用。
 * 這些素材的版權不屬於本組，不進 git，只放在組員自己的電腦上；資料夾不存在時網頁會自動略過。
 */
@Configuration
public class MediaConfig implements WebMvcConfigurer {

    /** 搜尋動畫的種類 → classpath 資料夾。網址是 /cutscene/{種類}/{檔名}。 */
    public static final Map<String, String> CUTSCENE_FOLDERS = Map.of(
            "henshin", "henshin/henshin-by-form/", // 搜尋等待時隨機輪播
            "kick", "super-kick/",                 // 搜尋成功：播完一支就顯示結果
            "bomb", "bomb/");                      // 搜尋失敗

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        registry.addResourceHandler("/music/**").addResourceLocations("classpath:/music/");
        registry.addResourceHandler("/logo/**").addResourceLocations("classpath:/logo/");
        CUTSCENE_FOLDERS.forEach((kind, folder) -> registry
                .addResourceHandler("/cutscene/" + kind + "/**")
                .addResourceLocations("classpath:/" + folder));
    }
}
