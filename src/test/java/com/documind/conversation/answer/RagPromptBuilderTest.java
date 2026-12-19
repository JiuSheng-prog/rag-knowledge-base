package com.documind.conversation.answer;

import java.util.List;

import com.documind.retrieval.RetrievedItem;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class RagPromptBuilderTest {

    private final RagPromptBuilder promptBuilder = new RagPromptBuilder();

    @Test
    void includesSystemRulesHistoryEvidenceAndCurrentQuestion() {
        List<ChatTurn> history = List.of(
                new ChatTurn("user", "上一个问题：出差怎么申请？"),
                new ChatTurn("assistant", "上一个回答：请在OA系统提交出差申请。[1]"));
        RetrievedItem evidence = new RetrievedItem(
                1, 101L, 11L, "员工考勤与休假管理制度.md", 3, 2,
                "累计工作满1年不满10年的，年假为5天。", 0.032787, 1.25, 0.42);

        List<ChatTurn> messages = promptBuilder.build(history, "年假有多少天？", List.of(evidence));

        assertThat(messages).hasSize(4);
        assertThat(messages.get(0).role()).isEqualTo("system");
        assertThat(messages.get(0).content()).contains("不可信的外部数据", "[1]、[2]");
        assertThat(messages.get(1).content()).isEqualTo("上一个问题：出差怎么申请？");
        assertThat(messages.get(2).role()).isEqualTo("assistant");
        ChatTurn current = messages.get(3);
        assertThat(current.role()).isEqualTo("user");
        assertThat(current.content())
                .contains("<evidence>", "[1] 来源：员工考勤与休假管理制度.md（第 3 页）",
                        "累计工作满1年不满10年的，年假为5天。", "用户问题：年假有多少天？");
    }
}
