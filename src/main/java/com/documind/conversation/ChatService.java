package com.documind.conversation;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

import com.documind.common.ApiException;
import com.documind.config.RagProperties;
import com.documind.conversation.answer.ChatCompletionClient;
import com.documind.conversation.answer.ChatTurn;
import com.documind.conversation.answer.CitationSupport;
import com.documind.conversation.answer.LlmClientException;
import com.documind.conversation.answer.OfflineAnswerGenerator;
import com.documind.conversation.answer.OfflineAnswerGenerator.GeneratedAnswer;
import com.documind.conversation.answer.RagPromptBuilder;
import com.documind.conversation.dto.AskRequest;
import com.documind.conversation.dto.AskResponse;
import com.documind.retrieval.KnowledgeRetrievalService;
import com.documind.retrieval.RetrievedItem;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 一次问答的编排：读取历史 -> 混合检索 -> LLM 或离线生成 -> 校验引用 -> 持久化用户/助手消息。
 * 未配置 LLM、LLM 调用失败、LLM 返回空内容或无效引用时，都能得到非空的确定性结果。
 */
@Service
public class ChatService {

    private static final Logger log = LoggerFactory.getLogger(ChatService.class);
    private static final int MAX_TITLE_CODE_POINTS = 28;
    private static final int MAX_WARNING_CHARS = 900;

    private final ConversationRepository conversationRepository;
    private final MessageRepository messageRepository;
    private final KnowledgeRetrievalService retrievalService;
    private final OfflineAnswerGenerator offlineAnswerGenerator;
    private final RagPromptBuilder promptBuilder;
    private final ChatCompletionClient chatCompletionClient;
    private final MessageViewMapper messageViewMapper;
    private final RagProperties ragProperties;

    public ChatService(
            ConversationRepository conversationRepository,
            MessageRepository messageRepository,
            KnowledgeRetrievalService retrievalService,
            OfflineAnswerGenerator offlineAnswerGenerator,
            RagPromptBuilder promptBuilder,
            ChatCompletionClient chatCompletionClient,
            MessageViewMapper messageViewMapper,
            RagProperties ragProperties) {
        this.conversationRepository = conversationRepository;
        this.messageRepository = messageRepository;
        this.retrievalService = retrievalService;
        this.offlineAnswerGenerator = offlineAnswerGenerator;
        this.promptBuilder = promptBuilder;
        this.chatCompletionClient = chatCompletionClient;
        this.messageViewMapper = messageViewMapper;
        this.ragProperties = ragProperties;
    }

    @Transactional
    public AskResponse ask(Long conversationId, AskRequest request) {
        Conversation conversation = conversationRepository.findById(conversationId)
                .orElseThrow(() -> new ApiException(
                        HttpStatus.NOT_FOUND, "CONVERSATION_NOT_FOUND", "会话不存在或已被删除"));
        if (request == null || request.question() == null || request.question().isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "问题不能为空");
        }
        String question = request.question().strip();

        List<ChatTurn> history = loadHistory(conversationId);
        int topK = request.topK() == null ? ragProperties.topK() : request.topK();
        List<RetrievedItem> retrieved = retrievalService.retrieve(question, topK);

        GeneratedAnswer generated;
        AnswerMode answerMode;
        String warning = null;

        if (retrieved.isEmpty() || !chatCompletionClient.isConfigured()) {
            generated = offlineAnswerGenerator.generate(question, retrieved);
            answerMode = AnswerMode.OFFLINE;
        } else {
            try {
                List<ChatTurn> prompt = promptBuilder.build(history, question, retrieved);
                String rawAnswer = chatCompletionClient.complete(prompt);
                String normalizedAnswer = CitationSupport.normalize(rawAnswer).strip();
                CitationSupport.CitationInspection inspection =
                        CitationSupport.inspect(normalizedAnswer, retrieved.size());
                if (normalizedAnswer.isEmpty()) {
                    throw new LlmClientException("LLM 返回了空内容");
                }
                if (inspection.hasInvalidReference()) {
                    throw new LlmClientException("LLM 回答包含无效的引用编号");
                }
                if (inspection.citedNumbers().isEmpty()) {
                    throw new LlmClientException("LLM 回答未包含有效引用");
                }
                Set<Integer> citedNumbers = inspection.citedNumbers();
                List<RetrievedItem> citations = retrieved.stream()
                        .filter(item -> citedNumbers.contains(item.citationNo()))
                        .sorted(Comparator.comparingInt(RetrievedItem::citationNo))
                        .toList();
                generated = new GeneratedAnswer(normalizedAnswer, citations);
                answerMode = AnswerMode.LLM;
            } catch (LlmClientException exception) {
                llmFallbackLog(exception);
                generated = offlineAnswerGenerator.generate(question, retrieved);
                answerMode = AnswerMode.OFFLINE_FALLBACK;
                String reason = exception.getMessage() == null
                        ? "未知错误"
                        : exception.getMessage().replaceAll("\\s+", " ").strip();
                warning = truncateWarning("LLM 调用失败，已自动降级为离线回答：" + reason);
            }
        }

        boolean firstMessage = messageRepository.countByConversationId(conversationId) == 0;
        if (firstMessage && Conversation.DEFAULT_TITLE.equals(conversation.getTitle())) {
            conversation.rename(buildTitle(question));
        }
        conversation.touch();

        Message userMessage = Message.user(conversation, question);
        Message assistantMessage = Message.assistant(
                conversation,
                generated.answer(),
                messageViewMapper.writeItems(generated.citations()),
                messageViewMapper.writeItems(retrieved),
                answerMode,
                warning);
        messageRepository.save(userMessage);
        messageRepository.save(assistantMessage);

        return new AskResponse(
                conversationId,
                assistantMessage.getId(),
                generated.answer(),
                generated.citations(),
                retrieved,
                answerMode,
                warning);
    }

    private List<ChatTurn> loadHistory(Long conversationId) {
        if (ragProperties.historyMessages() == 0) {
            return List.of();
        }
        Page<Message> page = messageRepository.findByConversationIdOrderByIdDesc(
                conversationId, PageRequest.of(0, ragProperties.historyMessages()));
        List<Message> recentMessages = new ArrayList<>(page.getContent());
        Collections.reverse(recentMessages);
        List<ChatTurn> history = new ArrayList<>(recentMessages.size());
        for (Message message : recentMessages) {
            String role = message.getRole() == MessageRole.ASSISTANT ? "assistant" : "user";
            history.add(new ChatTurn(role, message.getContent()));
        }
        return history;
    }

    private static void llmFallbackLog(LlmClientException exception) {
        log.warn("LLM 回答失败或引用无效，已降级到离线回答器：{}", exception.getMessage());
    }

    private static String buildTitle(String question) {
        String singleLine = question.replaceAll("\\s+", " ").strip();
        if (singleLine.codePointCount(0, singleLine.length()) <= MAX_TITLE_CODE_POINTS) {
            return singleLine;
        }
        int endIndex = singleLine.offsetByCodePoints(0, MAX_TITLE_CODE_POINTS);
        return singleLine.substring(0, endIndex) + "…";
    }

    private static String truncateWarning(String warning) {
        if (warning.length() <= MAX_WARNING_CHARS) {
            return warning;
        }
        return warning.substring(0, MAX_WARNING_CHARS - 1) + "…";
    }
}
