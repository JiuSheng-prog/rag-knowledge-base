package com.documind.conversation.answer;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class CitationSupportTest {

    @Test
    void normalizesFullWidthCitationBrackets() {
        String normalized = CitationSupport.normalize("根据制度【1】，年假为5天［2］。");

        assertThat(normalized).isEqualTo("根据制度[1]，年假为5天[2]。");
    }

    @Test
    void extractsValidCitationsAndDetectsOutOfRangeReferences() {
        CitationSupport.CitationInspection valid =
                CitationSupport.inspect("年假为5天[1]，需要提前申请[2]，另见[1]。", 2);
        CitationSupport.CitationInspection invalid =
                CitationSupport.inspect("年假为5天[3]。", 2);

        assertThat(valid.hasInvalidReference()).isFalse();
        assertThat(valid.citedNumbers()).containsExactly(1, 2);
        assertThat(invalid.hasInvalidReference()).isTrue();
        assertThat(invalid.citedNumbers()).isEmpty();
    }
}
