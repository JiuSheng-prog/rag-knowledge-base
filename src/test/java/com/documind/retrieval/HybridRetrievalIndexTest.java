package com.documind.retrieval;

import java.util.List;

import com.documind.retrieval.embedding.HashEmbeddingService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class HybridRetrievalIndexTest {

    private HybridRetrievalIndex index;

    @BeforeEach
    void setUp() {
        List<ChunkSnapshot> chunks = List.of(
                new ChunkSnapshot(
                        1L, 11L, "员工考勤与休假制度.md", null, 1,
                        "员工依法享有带薪年假。累计工作满1年不满10年的，年假为5天；满10年不满20年的，年假为10天。"
                                + "年假申请应至少提前3个工作日提交。"),
                new ChunkSnapshot(
                        2L, 12L, "费用报销管理制度.md", null, 1,
                        "员工报销发票应在费用发生后15个工作日内提交，并附审批单和消费明细。"
                                + "出差住宿标准为一线城市600元每晚，其他城市450元每晚。"),
                new ChunkSnapshot(
                        3L, 13L, "信息安全管理制度.md", null, 1,
                        "密码设置要求如下：密码长度不得少于12位，且至少包含三类字符。"
                                + "所有员工必须启用多因素认证，并每90天更换一次密码。"));
        index = new HybridRetrievalIndex(chunks, new HashEmbeddingService(256), 10, 60, 0.01);
    }

    @Test
    void bm25AndVectorRecallBothFindTheAnnualLeaveChunk() {
        List<SearchHit> hits = index.search("年假有多少天", 3);

        assertThat(hits).isNotEmpty();
        SearchHit top = hits.get(0);
        assertThat(top.chunk().chunkId()).isEqualTo(1L);
        assertThat(top.chunk().documentName()).isEqualTo("员工考勤与休假制度.md");
        assertThat(top.bm25Score()).isNotNull().isGreaterThan(0.0);
        assertThat(top.vectorScore()).isNotNull().isGreaterThan(0.0);
        assertThat(top.score()).isGreaterThan(0.0);
    }

    @Test
    void passwordQueryRanksSecurityPolicyFirstWithBothRetrievers() {
        List<SearchHit> hits = index.search("密码长度要求", 3);

        assertThat(hits).isNotEmpty();
        SearchHit top = hits.get(0);
        assertThat(top.chunk().chunkId()).isEqualTo(3L);
        assertThat(top.chunk().documentName()).isEqualTo("信息安全管理制度.md");
        assertThat(top.bm25Score()).isNotNull().isGreaterThan(0.0);
        assertThat(top.vectorScore()).isNotNull().isGreaterThan(0.0);
    }

    @Test
    void rrfFusesContributionsFromBothRankers() {
        SearchHit top = index.search("密码长度要求", 3).get(0);

        // 两路都命中同一分块时，RRF 分数会大于任意单路第一名所能贡献的 1/(rrfK+1)。
        assertThat(top.bm25Score()).isNotNull();
        assertThat(top.vectorScore()).isNotNull();
        assertThat(top.score()).isGreaterThan(1.0 / (60 + 1));
        assertThat(top.score()).isLessThanOrEqualTo(2.0 / (60 + 1) + 1e-12);
    }

    @Test
    void unrelatedQueryReturnsNoEvidence() {
        assertThat(index.search("zzzzzz", 3)).isEmpty();
        assertThat(index.search("  ", 3)).isEmpty();
    }
}
