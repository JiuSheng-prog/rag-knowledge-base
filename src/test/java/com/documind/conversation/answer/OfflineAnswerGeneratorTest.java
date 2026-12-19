package com.documind.conversation.answer;

import java.util.List;

import com.documind.conversation.answer.OfflineAnswerGenerator.GeneratedAnswer;
import com.documind.retrieval.RetrievedItem;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class OfflineAnswerGeneratorTest {

    private final OfflineAnswerGenerator generator = new OfflineAnswerGenerator();

    @Test
    void extractsRelevantSentenceAndCitesOnlyTheUsedEvidence() {
        RetrievedItem annualLeave = evidence(
                1, "员工考勤与休假管理制度.md",
                "累计工作满1年不满10年的，年假为5天。年假申请应至少提前3个工作日提交。");
        RetrievedItem expense = evidence(
                2, "费用报销管理制度.md",
                "员工报销发票应在费用发生后15个工作日内提交，并附审批单。");

        GeneratedAnswer result = generator.generate("年假有多少天？", List.of(annualLeave, expense));

        assertThat(result.answer()).contains("年假为5天", "[1]");
        assertThat(result.answer()).doesNotContain("15个工作日");
        assertThat(result.answer()).doesNotContain("[2]");
        assertThat(result.citations()).extracting(RetrievedItem::citationNo).containsExactly(1);
        assertThat(result.citations().get(0).documentName()).contains("考勤");
    }

    @Test
    void answerChangesWithRetrievedEvidenceInsteadOfReturningAFixedTemplate() {
        RetrievedItem expense = evidence(
                1, "费用报销管理制度.md",
                "员工报销发票应在费用发生后15个工作日内提交，并附审批单。");

        GeneratedAnswer result = generator.generate("报销发票多久内提交？", List.of(expense));

        assertThat(result.answer()).contains("15个工作日", "[1]");
        assertThat(result.answer()).doesNotContain("年假");
        assertThat(result.citations()).extracting(RetrievedItem::documentName)
                .containsExactly("费用报销管理制度.md");
    }

    @Test
    void returnsExplicitNoEvidenceAnswerWhenNothingMatches() {
        RetrievedItem annualLeave = evidence(
                1, "员工考勤与休假管理制度.md", "累计工作满1年不满10年的，年假为5天。");

        GeneratedAnswer result = generator.generate("火星基地什么时候开放？", List.of(annualLeave));
        GeneratedAnswer empty = generator.generate("年假有多少天？", List.of());

        assertThat(result.answer()).contains("未能在知识库中找到");
        assertThat(result.citations()).isEmpty();
        assertThat(empty.answer()).contains("未能在知识库中找到");
        assertThat(empty.citations()).isEmpty();
    }

    @Test
    void includesAdjacentTierSentencesSoAListQuestionGetsTheFullAnswer() {
        RetrievedItem annualLeave = evidence(
                1, "员工考勤与休假管理制度.md",
                "累计工作满1年不满10年的，年假为5天；满10年不满20年的，年假为10天；"
                        + "满20年及以上的，年假为15天。国家法定休假日、休息日不计入年假天数。");

        GeneratedAnswer result = generator.generate("年假有多少天？", List.of(annualLeave));

        assertThat(result.answer()).contains("年假为5天", "年假为10天", "年假为15天");
        assertThat(result.citations()).extracting(RetrievedItem::citationNo).containsExactly(1);
        assertThat(result.answer()).doesNotContain("[2]");
    }

    @Test
    void keepsTheSpecificTimingSentenceEvenWhenAnotherChunkHasMoreInvoiceRules() {
        RetrievedItem invoiceRules = evidence(
                1, "费用报销管理制度.md",
                "报销发票的抬头必须为公司全称，纳税人识别号必须准确完整。"
                        + "发票内容应与实际业务一致，不得使用与实际消费不符的发票，不得拆分开票，不得提交连号、重复或来源不明的发票。"
                        + "单张发票金额超过1000元的，应同时提交消费明细或服务清单。"
                        + "电子发票须上传PDF原件，并在报销单中填写发票号码；");
        RetrievedItem submissionDeadline = evidence(
                2, "费用报销管理制度.md",
                "员工应在费用发生后15个工作日内提交报销申请，最晚不得超过30个自然日；"
                        + "逾期未报销的，财务部原则上不再受理。");

        GeneratedAnswer result = generator.generate(
                "报销发票需要在多久内提交？", List.of(invoiceRules, submissionDeadline));

        assertThat(result.answer()).contains("15个工作日");
        assertThat(result.citations()).extracting(RetrievedItem::citationNo).contains(2);
        assertThat(result.answer()).contains("报销发票的抬头必须为公司全称");
    }

    @Test
    void stripsMarkdownHeadingsAndListMarkersFromExtractedSentences() {
        RetrievedItem expense = evidence(
                2, "费用报销管理制度.md",
                "## 员工报销发票管理要求\n\n"
                        + "- 报销发票的抬头必须为公司全称。\n"
                        + "- 发票内容应与实际业务一致，不得拆分开票。");

        GeneratedAnswer result = generator.generate("报销发票有什么要求？", List.of(expense));

        assertThat(result.answer()).doesNotContain("##");
        assertThat(result.answer()).doesNotContain("员工报销发票管理要求");
        assertThat(result.answer()).doesNotContain("- - ");
        assertThat(result.answer()).contains("报销发票的抬头必须为公司全称", "发票内容应与实际业务一致");
        assertThat(result.citations()).extracting(RetrievedItem::citationNo).containsExactly(2);
    }

    @Test
    void everyCitationMarkerInTheAnswerHasACorrespondingCitation() {
        RetrievedItem annualLeave = evidence(
                1, "员工考勤与休假管理制度.md",
                "员工依法享有带薪年假。累计工作满1年不满10年的，年假为5天；满10年不满20年的，年假为10天。");
        RetrievedItem expense = evidence(
                2, "费用报销管理制度.md", "员工报销发票应在费用发生后15个工作日内提交。");

        GeneratedAnswer result = generator.generate("带薪年假有多少天？", List.of(annualLeave, expense));

        CitationSupport.CitationInspection inspection =
                CitationSupport.inspect(result.answer(), 2);
        assertThat(inspection.hasInvalidReference()).isFalse();
        assertThat(inspection.citedNumbers()).isNotEmpty();
        assertThat(result.citations()).extracting(RetrievedItem::citationNo)
                .containsExactlyElementsOf(inspection.citedNumbers());
    }

    private static RetrievedItem evidence(int citationNo, String documentName, String snippet) {
        return new RetrievedItem(
                citationNo,
                100L + citationNo,
                10L + citationNo,
                documentName,
                null,
                citationNo,
                snippet,
                0.032787,
                1.25,
                0.42);
    }
}
