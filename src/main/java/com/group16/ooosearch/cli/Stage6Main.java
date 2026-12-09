package com.group16.ooosearch.cli;

import com.group16.ooosearch.engine.FakeSearchEngine;
import com.group16.ooosearch.engine.RealSearchEngine;
import com.group16.ooosearch.engine.SearchEngine;
import com.group16.ooosearch.engine.SearchResponse;
import com.group16.ooosearch.llm.PromptBuilder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Stage 6 命令列工具：讀取 evaluation/questions.csv，呼叫搜尋引擎並輸出可直接貼到
 * ChatGPT / Gemini / DeepSeek 網頁介面的對照組與 RAG Prompt。
 */
public class Stage6Main {

    private static final Path QUESTIONS_FILE = Path.of("evaluation", "questions.csv");
    private static final Path PROMPTS_DIR = Path.of("evaluation", "prompts");
    private static final String FENCE = "\u0060\u0060\u0060";

    private record EvalQuestion(String id, String category, String searchQuery, String question, String referenceAnswer) {
    }

    public static void main(String[] args) throws Exception {
        boolean useFake = false;
        String targetId = null;

        for (String arg : args) {
            if ("--fake".equalsIgnoreCase(arg)) {
                useFake = true;
            } else if (!arg.isBlank()) {
                targetId = arg.strip();
            }
        }

        List<EvalQuestion> allQuestions = loadQuestions(QUESTIONS_FILE);
        List<EvalQuestion> selected = new ArrayList<>();
        for (EvalQuestion q : allQuestions) {
            if (targetId == null || q.id().equalsIgnoreCase(targetId)) {
                selected.add(q);
            }
        }

        if (selected.isEmpty()) {
            System.err.println("找不到題號：" + targetId + "（請確認 evaluation/questions.csv）");
            return;
        }

        SearchEngine engine = useFake
                ? new FakeSearchEngine()
                : RealSearchEngine.createDefault().onProgress(System.out::println);
        PromptBuilder builder = new PromptBuilder();
        Files.createDirectories(PROMPTS_DIR);

        StringBuilder summary = new StringBuilder("# Stage 6 LLM 比較用 Prompt 彙整\n\n");
        for (EvalQuestion q : selected) {
            System.out.printf("===== [%s] 搜尋關鍵字：%s =====%n", q.id(), q.searchQuery());
            SearchResponse response = engine.search(q.searchQuery());

            String baseline = builder.buildBaselinePrompt(q.question());
            String rag = builder.buildRagPrompt(q.question(), response);

            Files.writeString(PROMPTS_DIR.resolve(q.id() + "-baseline.txt"), baseline, StandardCharsets.UTF_8);
            Files.writeString(PROMPTS_DIR.resolve(q.id() + "-rag.txt"), rag, StandardCharsets.UTF_8);

            summary.append("## ").append(q.id()).append("（").append(q.category()).append("）\n\n");
            summary.append("- **搜尋詞**：").append(q.searchQuery()).append("\n");
            summary.append("- **參考答案**：").append(q.referenceAnswer()).append("\n\n");
            summary.append("### 對照組（純 LLM）\n\n").append(FENCE).append("text\n").append(baseline).append(FENCE).append("\n\n");
            summary.append("### 實驗組（加上 OOO 搜尋引擎 RAG）\n\n").append(FENCE).append("text\n").append(rag).append(FENCE).append("\n\n---\n\n");
        }

        Path summaryFile = PROMPTS_DIR.resolve("all-prompts.md");
        Files.writeString(summaryFile, summary.toString(), StandardCharsets.UTF_8);
        System.out.println("\n完成！已輸出 " + selected.size() + " 題 Prompt 至 " + PROMPTS_DIR.toAbsolutePath());
    }

    private static List<EvalQuestion> loadQuestions(Path csvPath) throws IOException {
        List<String> lines = Files.readAllLines(csvPath, StandardCharsets.UTF_8);
        List<EvalQuestion> list = new ArrayList<>();
        for (int i = 1; i < lines.size(); i++) {
            String line = lines.get(i).strip();
            if (line.isEmpty()) {
                continue;
            }
            List<String> cols = parseCsvLine(line);
            if (cols.size() >= 5) {
                list.add(new EvalQuestion(cols.get(0), cols.get(1), cols.get(2), cols.get(3), cols.get(4)));
            }
        }
        return list;
    }

    private static List<String> parseCsvLine(String line) {
        List<String> cols = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean inQuotes = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '"') {
                if (inQuotes && i + 1 < line.length() && line.charAt(i + 1) == '"') {
                    current.append('"');
                    i++;
                } else {
                    inQuotes = !inQuotes;
                }
            } else if (c == ',' && !inQuotes) {
                cols.add(current.toString().strip());
                current.setLength(0);
            } else {
                current.append(c);
            }
        }
        cols.add(current.toString().strip());
        return cols;
    }
}