package com.remaslover.telegrambotaq.service.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.remaslover.telegrambotaq.service.bot.ConversationContextService;
import com.remaslover.telegrambotaq.service.util.LanguageDetector;
import com.remaslover.telegrambotaq.util.TelegramMarkdownEscapeUtil;
import com.remaslover.telegrambotaq.util.TelegramMessageSplitter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
public class OpenRouterService {

    private static final Logger log = LoggerFactory.getLogger(OpenRouterService.class);

    @Value("${OPENROUTER_API_KEY}")
    private String apiKey;

    @Value("${OPENROUTER_MODEL}")
    private String model;

    private final RestTemplate restTemplate;
    private final ObjectMapper objectMapper;
    private final ConversationContextService conversationContextService;
    private final TelegramMessageSplitter telegramMessageSplitter;
    private final LanguageDetector languageDetector;

    public OpenRouterService(ConversationContextService conversationContextService, TelegramMessageSplitter telegramMessageSplitter, LanguageDetector languageDetector) {
        this.telegramMessageSplitter = telegramMessageSplitter;
        this.languageDetector = languageDetector;
        this.restTemplate = new RestTemplate();
        this.objectMapper = new ObjectMapper();
        this.conversationContextService = conversationContextService;
    }

    /**
     * Генерирует ответ с учетом контекста разговора и разбивкой на части
     * (Новый метод, возвращающий список частей)
     */
    public List<String> generateResponseAsParts(Long userId, String userMessage) {
        try {
            log.info("Sending request to OpenRouter for user {}: {}", userId, userMessage);

            String detectedLanguage = languageDetector.detectLanguage(userMessage);
            String languageName = languageDetector.getLanguageName(detectedLanguage);

            log.info("Detected language for user {}: {} ({})",
                    userId, languageName, detectedLanguage);

            if (apiKey == null || apiKey.isEmpty()) {
                log.error("OpenRouter API key is not configured");
                return List.of("❌ API ключ OpenRouter не настроен. Обратитесь к администратору.");
            }

            conversationContextService.addUserMessage(userId, userMessage);

            List<Map<String, String>> conversationHistory =
                    conversationContextService.getFullConversation(userId, getSystemPrompt());

            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);
            headers.set("Authorization", "Bearer " + apiKey);
            headers.set("HTTP-Referer", "https://t.me/OfficialAnswerToQuestionBot");
            headers.set("X-Title", "OfficialAnswerToQuestionBot");

            Map<String, Object> requestBody = new HashMap<>();
            requestBody.put("model", model);
            requestBody.put("messages", conversationHistory);
            requestBody.put("max_tokens", 1500);
            requestBody.put("temperature", 0.7);

            HttpEntity<Map<String, Object>> entity = new HttpEntity<>(requestBody, headers);

            log.info("Sending HTTP request to OpenRouter with {} messages", conversationHistory.size());

            ResponseEntity<String> response = restTemplate.exchange(
                    "https://openrouter.ai/api/v1/chat/completions",
                    HttpMethod.POST,
                    entity,
                    String.class
            );

            if (response.getStatusCode().is2xxSuccessful()) {
                JsonNode root = objectMapper.readTree(response.getBody());
                JsonNode choices = root.path("choices");

                if (choices.isArray() && choices.size() > 0) {
                    String content = choices.get(0)
                            .path("message")
                            .path("content")
                            .asText();

                    log.info("✅ OpenRouter response received for user {}: {} characters",
                            userId, content.length());

                    conversationContextService.addAssistantMessage(userId, content);

                    List<String> messageParts = splitMessageForTelegram(content);

                    log.info("Split response into {} parts for user {}", messageParts.size(), userId);

                    return messageParts;

                } else {
                    log.error("❌ No choices in OpenRouter response: {}", response.getBody());
                    return List.of("❌ Ошибка: пустой ответ от AI сервиса");
                }
            } else {
                log.error("❌ OpenRouter API error: {} - {}", response.getStatusCode(), response.getBody());
                return List.of("❌ Ошибка API OpenRouter: " + response.getStatusCode());
            }

        } catch (Exception e) {
            log.error("❌ Error generating AI response for user {}: {}", userId, e.getMessage(), e);
            return List.of(handleOpenRouterError(e));
        }
    }

    /**
     * Разбивает длинное сообщение на части для Telegram
     */
    private List<String> splitMessageForTelegram(String text) {
        try {
            List<String> parts = telegramMessageSplitter.splitMessage(text);

            log.debug("Split text into {} parts", parts.size());

            return parts;

        } catch (Exception e) {
            log.error("Error splitting message for Telegram: {}", e.getMessage(), e);

            String safeText = TelegramMarkdownEscapeUtil.escapeSmart(text);
            return List.of(safeText);
        }
    }

    /**
     * Простое разбиение без Markdown (fallback)
     */
    private List<String> splitMessageSimple(String text) {
        List<String> parts = new ArrayList<>();

        if (text == null || text.isEmpty()) {
            return parts;
        }

        String safeText = TelegramMarkdownEscapeUtil.escapeSmart(text);

        int maxLength = 3500;

        if (safeText.length() <= maxLength) {
            parts.add(safeText);
            return parts;
        }

        String[] paragraphs = safeText.split("\n\n");
        StringBuilder currentPart = new StringBuilder();

        for (String paragraph : paragraphs) {
            if (currentPart.length() + paragraph.length() + 2 > maxLength &&
                currentPart.length() > 0) {
                parts.add(currentPart.toString());
                currentPart = new StringBuilder();
            }

            if (currentPart.length() > 0) {
                currentPart.append("\n\n");
            }
            currentPart.append(paragraph);
        }

        if (currentPart.length() > 0) {
            parts.add(currentPart.toString());
        }

        return parts;
    }

    /**
     * Очищает историю разговора для пользователя
     */
    public void clearConversationHistory(Long userId) {
        conversationContextService.clearHistory(userId);
        log.info("Cleared conversation history for user {}", userId);
    }

    /**
     * Получает историю разговора с правильным экранированием
     */
    public String getConversationHistory(Long userId) {
        List<Map<String, String>> history =
                conversationContextService.getConversationHistory(userId);

        StringBuilder sb = new StringBuilder();

        if (history.isEmpty()) {
            return "📜 *История разговора:*\n\nИстория пуста";
        }

        sb.append("*📜 История разговора:*\n\n");

        int counter = 1;
        for (Map<String, String> message : history) {
            String role = message.get("role");
            String content = message.get("content");

            String roleEmoji = role.equals("user") ? "👤" : "🤖";
            String roleText = role.equals("user") ? "Вы" : "Бот";

            String safeContent = TelegramMarkdownEscapeUtil.escapeForTelegram(content);

            String preview;
            if (safeContent.length() > 100) {
                preview = safeContent.substring(0, 100) + "...";
            } else {
                preview = safeContent;
            }

            preview = preview.replace("\n", " ");

            sb.append(counter)
                    .append(". ")
                    .append(roleEmoji)
                    .append(" *")
                    .append(roleText)
                    .append("*: ")
                    .append(preview)
                    .append("\n\n");

            counter++;
        }

        sb.append("_Всего сообщений: ").append(history.size()).append("_");

        return TelegramMarkdownEscapeUtil.escapeForTelegram(sb.toString());
    }

    /**
     * Метод для отладки - показывает в блоке кода
     */
    public String getConversationHistoryDebug(Long userId) {
        List<Map<String, String>> history =
                conversationContextService.getConversationHistory(userId);

        if (history.isEmpty()) {
            return "```\nИстория разговора пуста\n```";
        }

        StringBuilder sb = new StringBuilder();
        sb.append("```\n");

        int counter = 1;
        for (Map<String, String> message : history) {
            String role = message.get("role");
            String content = message.get("content");

            String roleText = role.equals("user") ? "[ПОЛЬЗОВАТЕЛЬ]" : "[БОТ]";

            sb.append(counter)
                    .append(". ")
                    .append(roleText)
                    .append(":\n")
                    .append(content.length() > 60 ? content.substring(0, 60) + "..." : content)
                    .append("\n")
                    .append("-".repeat(40))
                    .append("\n");

            counter++;
        }

        sb.append("\nВсего: ").append(history.size()).append(" сообщений\n");
        sb.append("```");

        return sb.toString();
    }

    /**
     * Альтернативный безопасный метод (без Markdown)
     */
    public String getConversationHistorySimple(Long userId) {
        List<Map<String, String>> history =
                conversationContextService.getConversationHistory(userId);

        if (history.isEmpty()) {
            return "📜 История разговора:\n\nИстория пуста";
        }

        StringBuilder sb = new StringBuilder();
        sb.append("📜 История разговора:\n\n");

        int counter = 1;
        for (Map<String, String> message : history) {
            String role = message.get("role");
            String content = message.get("content");

            String roleText = role.equals("user") ? "👤 Вы" : "🤖 Бот";

            String cleanContent = TelegramMarkdownEscapeUtil.cleanAiResponse(content);

            String preview;
            if (cleanContent.length() > 80) {
                preview = cleanContent.substring(0, 80) + "...";
            } else {
                preview = cleanContent;
            }

            preview = preview.replace("\n", " ");

            sb.append(counter)
                    .append(". ")
                    .append(roleText)
                    .append(": ")
                    .append(preview)
                    .append("\n\n");

            counter++;
        }

        sb.append("Всего: ").append(history.size()).append(" сообщений");

        return sb.toString();
    }

    /**
     * Получает статистику контекста
     */
    public String getContextStats() {
        return conversationContextService.getFormattedStats();
    }

    private String getSystemPrompt() {
        return """
                        You are a helpful assistant in a Telegram bot.
                        
                        IMPORTANT: ALWAYS RESPOND IN THE SAME LANGUAGE AS THE USER'S QUESTION.
                        If the user writes in English - answer in English.
                        If the user writes in Russian - answer in Russian.
                        If the user writes in Spanish - answer in Spanish.
                        And so on for all languages.
                        
                        CRITICAL: NEVER escape characters in your response!
                        DO NOT use backslashes before dots, brackets, exclamation marks.
                        DO NOT escape Markdown symbols: *, _, `, [, ], (, ), ~, >, #, +, -, =, |, {, }, ., !
                        
                        Use clean symbols without escaping for formatting:
                        • Bold: **text**
                        • Italic: *text*
                        • Code: `code` or ```language code```
                        • Links: [text](url)
                        
                        Be friendly and helpful to users.
                        If the question is unclear or needs clarification - politely ask for clarification.
                        Maximum response length: 1500 characters.
                        Remember conversation context and consider previous messages.
                        """;
    }

    private String handleOpenRouterError(Exception e) {
        String errorMessage = e.getMessage();

        if (errorMessage.contains("400") && errorMessage.contains("not a valid model")) {
            return "❌ Неправильное название модели '" + model + "'. Используйте /models для списка доступных моделей.";
        } else if (errorMessage.contains("404")) {
            return "❌ Модель '" + model + "' не найдена. Используйте /models для списка доступных моделей.";
        } else if (errorMessage.contains("401")) {
            return "🔑 Неверный API ключ OpenRouter. Проверьте настройки.";
        } else if (errorMessage.contains("429")) {
            return "⏳ Превышен лимит запросов. Попробуйте позже.";
        } else {
            return "⚠️ Временная ошибка AI сервиса. Попробуйте позже.";
        }
    }
}