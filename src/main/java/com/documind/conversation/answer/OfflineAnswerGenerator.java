package com.documind.conversation.answer;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import com.documind.document.chunking.TextSegmenter;
import com.documind.retrieval.RetrievedItem;
import com.documind.retrieval.TextTokenizer;
import org.springframework.stereotype.Component;

/**
 * 离线回答器：不调用任何外部服务，从检索到的分块中抽取与问题词项最相关的句子，并标注证据编号。
 * 答案完全由当前检索结果驱动，不是固定占位文本；没有匹配证据时会明确说明未找到依据。
 */
@Component
public class OfflineAnswerGenerator {

    private static final int MAX_SENTENCES = 4;
    private static final int MAX_SEEDS = 3;
    private static final int MAX_SEEDS_PER_EVIDENCE = 2;
    private static final int MAX_SENTENCE_CHARS = 260;
    private static final int MIN_SENTENCE_CHARS = 10;
    private static final double TIME_INTENT_BOOST = 0.25;
    private static final List<String> TIME_INTENT_MARKERS = List.of(
            "多久", "多长时间", "几天", "多少天", "何时", "什么时候",
            "期限", "时限", "截止", "逾期", "提前", "有效期", "日期", "几号", "工作日", "自然日");
    private static final Pattern TIME_CONSTRAINT = Pattern.compile(
            "(\\d+|[零一二三四五六七八九十百千万两半]+)\\s*(个)?\\s*"
                    + "(工作日|自然日|天|日|周|星期|个月|月|年|小时|分钟)(内|以内|之内|之前|前|后|以上|以下)?");
    private static final Pattern MARKDOWN_HEADING = Pattern.compile("^\\s{0,3}#{1,6}(\\s.*)?$");
    private static final Pattern MARKDOWN_RULE = Pattern.compile("^\\s{0,3}([-*_])\\s*(?:\\1\\s*){2,}$");
    private static final Pattern MARKDOWN_LIST_MARKER = Pattern.compile("^\\s*(?:[-*+]|\\d+[.)]|[•·])\\s+");
    private static final Pattern MARKDOWN_QUOTE_MARKER = Pattern.compile("^\\s{0,3}>\\s?");
    private static final Pattern MARKDOWN_LINK = Pattern.compile("\\[([^\\]]+)]\\([^)]*\\)");
    private static final String NO_EVIDENCE_ANSWER =
            "未能在知识库中找到与该问题直接相关的依据。请尝试补充更具体的关键词，或先上传相关制度文档后再提问。";

    public GeneratedAnswer generate(String question, List<RetrievedItem> evidence) {
        if (evidence == null || evidence.isEmpty()) {
            return noEvidence();
        }
        Set<String> questionTokens = new LinkedHashSet<>(TextTokenizer.tokenize(question));
        if (questionTokens.isEmpty()) {
            return noEvidence();
        }
        boolean timeIntent = hasTimeIntent(question);

        List<EvidenceSentences> sources = new ArrayList<>();
        List<SentenceCandidate> candidates = new ArrayList<>();
        for (RetrievedItem item : evidence) {
            List<String> sentences = TextSegmenter.splitSentences(stripMarkdown(item.snippet())).stream()
                    .map(String::strip)
                    .toList();
            List<Set<String>> sentenceTokens = new ArrayList<>(sentences.size());
            int sourceIndex = sources.size();
            for (int position = 0; position < sentences.size(); position++) {
                String sentence = sentences.get(position);
                Set<String> tokens = new HashSet<>(TextTokenizer.tokenize(sentence));
                sentenceTokens.add(tokens);
                if (sentence.codePointCount(0, sentence.length()) < MIN_SENTENCE_CHARS || tokens.isEmpty()) {
                    continue;
                }
                long matches = questionTokens.stream().filter(tokens::contains).count();
                if (matches == 0) {
                    continue;
                }
                double coverage = (double) matches / questionTokens.size();
                double density = (double) matches / tokens.size();
                double score = coverage * 0.7 + density * 0.3;
                if (timeIntent && TIME_CONSTRAINT.matcher(sentence).find()) {
                    score += TIME_INTENT_BOOST;
                }
                candidates.add(new SentenceCandidate(
                        sourceIndex, item, position, sentence, score, (int) matches));
            }
            sources.add(new EvidenceSentences(item, sentences, sentenceTokens));
        }

        if (candidates.isEmpty()) {
            return noEvidence();
        }

        // 重叠前缀偶尔会从句子中间开始；位置为 0 且恰好是另一条完整候选句后缀的片段不参与选句。
        List<SentenceCandidate> usable = candidates.stream()
                .filter(candidate -> !isBoundaryFragment(candidate, candidates))
                .toList();
        if (usable.isEmpty()) {
            usable = candidates;
        }
        List<SentenceCandidate> ordered = new ArrayList<>(usable);
        ordered.sort(Comparator
                .comparingDouble(SentenceCandidate::score).reversed()
                .thenComparingInt(candidate -> candidate.evidence().citationNo())
                .thenComparingInt(SentenceCandidate::position));

        List<SentenceCandidate> selected = new ArrayList<>();
        Set<String> selectedKeys = new HashSet<>();
        // 先选出最多 3 个最相关句子：首轮每个来源最多 2 句，避免高排名分块把其他分块中的关键事实挤掉，
        // 若名额仍未用满再跨来源补足。最后一个名额用于补充相邻条款上下文（如被拆开的“5 天 / 10 天 / 15 天”）。
        int seedLimit = Math.min(MAX_SEEDS, MAX_SENTENCES);
        Map<Integer, Integer> seedsPerEvidence = new HashMap<>();
        for (int pass = 0; pass < 2 && selected.size() < seedLimit; pass++) {
            for (SentenceCandidate seed : ordered) {
                if (selected.size() >= seedLimit) {
                    break;
                }
                int citationNo = seed.evidence().citationNo();
                if (pass == 0 && seedsPerEvidence.getOrDefault(citationNo, 0) >= MAX_SEEDS_PER_EVIDENCE) {
                    continue;
                }
                if (addIfNew(seed, selected, selectedKeys)) {
                    seedsPerEvidence.merge(citationNo, 1, Integer::sum);
                }
            }
        }
        List<SentenceCandidate> seeds = List.copyOf(selected);
        for (SentenceCandidate seed : seeds) {
            if (selected.size() >= MAX_SENTENCES) {
                break;
            }
            addRelevantNeighbours(seed, sources.get(seed.sourceIndex()), questionTokens, selected, selectedKeys);
        }

        selected.sort(Comparator
                .comparingLong((SentenceCandidate candidate) -> candidate.evidence().documentId())
                .thenComparingInt(candidate -> candidate.evidence().chunkIndex())
                .thenComparingInt(SentenceCandidate::position));

        Set<Integer> citedNumbers = new LinkedHashSet<>();
        StringBuilder answer = new StringBuilder("根据知识库中的相关条款，可参考以下内容：\n\n");
        for (SentenceCandidate candidate : selected) {
            answer.append("- ")
                    .append(truncate(candidate.sentence(), MAX_SENTENCE_CHARS))
                    .append('[')
                    .append(candidate.evidence().citationNo())
                    .append("]\n");
            citedNumbers.add(candidate.evidence().citationNo());
        }
        answer.append("\n以上为离线模式从检索结果中摘录的原文。");

        List<RetrievedItem> citations = evidence.stream()
                .filter(item -> citedNumbers.contains(item.citationNo()))
                .sorted(Comparator.comparingInt(RetrievedItem::citationNo))
                .toList();
        return new GeneratedAnswer(answer.toString(), citations);
    }

    /**
     * 列表型政策（例如“年假为 5 天；…10 天；…15 天”）被切成了相邻句子。选中最相关的一句后，
     * 优先补充同一证据分块中前后相邻、且仍与问题共享词项的句子，使摘录保持上下文完整。
     */
    private void addRelevantNeighbours(
            SentenceCandidate seed,
            EvidenceSentences source,
            Set<String> questionTokens,
            List<SentenceCandidate> selected,
            Set<String> selectedKeys) {
        int sentenceCount = source.sentences().size();
        for (int distance = 1; distance < sentenceCount && selected.size() < MAX_SENTENCES; distance++) {
            for (int direction : new int[]{-1, 1}) {
                if (selected.size() >= MAX_SENTENCES) {
                    return;
                }
                int position = seed.position() + direction * distance;
                if (position < 0 || position >= sentenceCount) {
                    continue;
                }
                String sentence = source.sentences().get(position);
                Set<String> tokens = source.sentenceTokens().get(position);
                if (!isRelevant(sentence, tokens, questionTokens, seed.matchedTokens())) {
                    continue;
                }
                int matches = countMatches(tokens, questionTokens);
                addIfNew(new SentenceCandidate(
                        seed.sourceIndex(), seed.evidence(), position, sentence, 0.0, matches),
                        selected, selectedKeys);
            }
        }
    }

    /**
     * 离线摘录面向最终用户展示，因此先去掉 Markdown 标题行、列表/引用标记与常见行内标记，
     * 避免“## 二、发票与报销凭证”之类标题被当成事实句子选入回答。
     */
    private static String stripMarkdown(String text) {
        if (text == null || text.isBlank()) {
            return "";
        }
        String normalized = text.replace("\r\n", "\n").replace('\r', '\n');
        StringBuilder cleaned = new StringBuilder(normalized.length());
        for (String line : normalized.split("\n", -1)) {
            if (MARKDOWN_HEADING.matcher(line).matches() || MARKDOWN_RULE.matcher(line).matches()) {
                continue;
            }
            String cleanedLine = MARKDOWN_QUOTE_MARKER.matcher(line).replaceFirst("");
            cleanedLine = MARKDOWN_LIST_MARKER.matcher(cleanedLine).replaceFirst("");
            cleanedLine = MARKDOWN_LINK.matcher(cleanedLine).replaceAll("$1");
            cleanedLine = cleanedLine.replace("**", "").replace("__", "").replace("`", "");
            cleaned.append(cleanedLine).append('\n');
        }
        return cleaned.toString();
    }

    private static boolean addIfNew(
            SentenceCandidate candidate,
            List<SentenceCandidate> selected,
            Set<String> selectedKeys) {
        if (selected.size() >= MAX_SENTENCES) {
            return false;
        }
        return selectedKeys.add(normalizeKey(candidate.sentence())) && selected.add(candidate);
    }

    private static boolean hasTimeIntent(String question) {
        if (question == null) {
            return false;
        }
        return TIME_INTENT_MARKERS.stream().anyMatch(question::contains)
                || TIME_CONSTRAINT.matcher(question).find();
    }

    private static boolean isRelevant(
            String sentence,
            Set<String> tokens,
            Set<String> questionTokens,
            int minimumMatches) {
        if (sentence.codePointCount(0, sentence.length()) < MIN_SENTENCE_CHARS || tokens.isEmpty()) {
            return false;
        }
        return countMatches(tokens, questionTokens) >= Math.max(1, minimumMatches);
    }

    private static int countMatches(Set<String> tokens, Set<String> questionTokens) {
        return (int) questionTokens.stream().filter(tokens::contains).count();
    }

    private static boolean isBoundaryFragment(SentenceCandidate candidate, List<SentenceCandidate> allCandidates) {
        if (candidate.position() != 0) {
            return false;
        }
        String normalized = normalizeKey(candidate.sentence());
        for (SentenceCandidate other : allCandidates) {
            if (other == candidate) {
                continue;
            }
            String otherNormalized = normalizeKey(other.sentence());
            if (otherNormalized.length() > normalized.length() && otherNormalized.endsWith(normalized)) {
                return true;
            }
        }
        return false;
    }

    private static String normalizeKey(String sentence) {
        return sentence.replaceAll("\\s+", "");
    }

    private static GeneratedAnswer noEvidence() {
        return new GeneratedAnswer(NO_EVIDENCE_ANSWER, List.of());
    }

    private static String truncate(String sentence, int maxCodePoints) {
        if (sentence.codePointCount(0, sentence.length()) <= maxCodePoints) {
            return sentence;
        }
        int endIndex = sentence.offsetByCodePoints(0, maxCodePoints);
        return sentence.substring(0, endIndex) + "…";
    }

    public record GeneratedAnswer(String answer, List<RetrievedItem> citations) {
    }

    private record SentenceCandidate(
            int sourceIndex,
            RetrievedItem evidence,
            int position,
            String sentence,
            double score,
            int matchedTokens) {
    }

    private record EvidenceSentences(
            RetrievedItem evidence,
            List<String> sentences,
            List<Set<String>> sentenceTokens) {
    }
}
