package com.group16.ooosearch.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class NdcgEvaluatorTest {

    @Test
    void matchesTheWorkedExampleInProposalSection26() {
        // 理想 [3,3,3]：IDCG ≈ 14.9；我們 [3,3,2] ≈ 0.87；Google [1,3,0] ≈ 0.36
        List<Double> judged = List.of(3.0, 3.0, 3.0, 2.0, 1.0, 0.0);
        assertEquals(14.92, NdcgEvaluator.dcg(List.of(3.0, 3.0, 3.0), 3), 0.01);
        assertEquals(0.87, NdcgEvaluator.ndcg(List.of(3.0, 3.0, 2.0), judged, 3), 0.01);
        assertEquals(0.36, NdcgEvaluator.ndcg(List.of(1.0, 3.0, 0.0), judged, 3), 0.01);
        assertEquals(0.0, NdcgEvaluator.ndcg(List.of(), List.of(0.0), 10));
    }

    @Test
    void scoresAveragedRaterSheets(@TempDir Path dir) throws IOException {
        Path sheet = dir.resolve("sheet.csv");
        Path sources = dir.resolve("sources.csv");
        Files.writeString(sheet, "query,item,url,rel_rater1,rel_rater2\n"
                + "貓咪,1,https://a,3,3\n貓咪,2,https://b,0,1\n貓咪,3,\"https://c,x\",2,\n", StandardCharsets.UTF_8);
        Files.writeString(sources, "query,url,google_rank,our_rank\n"
                + "貓咪,https://a,2,1\n貓咪,https://b,1,\n貓咪,\"https://c,x\",,2\n", StandardCharsets.UTF_8);
        String md = NdcgEvaluator.score(sheet, sources, dir.resolve("out.md"));
        assertTrue(md.contains("| 貓咪 |"), md);
        // rel：a = 3、b = 0.5（兩人平均）、c = 2；理想 [3, 2, 0.5]
        // 我們 [3, 2] → 8.89 / 9.10 = 0.977；Google [0.5, 3] → 4.83 / 9.10 = 0.531
        assertTrue(md.contains("| 貓咪 | 0.531 | 0.977 |"), md);
    }
}
