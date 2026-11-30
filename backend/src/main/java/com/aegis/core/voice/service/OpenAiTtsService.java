package com.aegis.core.voice.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestTemplate;

import java.util.List;
import java.util.Set;

/**
 * Synthesizes natural neural speech using OpenAI's Text-to-Speech API.
 */
@Service
public class OpenAiTtsService {

    private static final Logger logger = LoggerFactory.getLogger(OpenAiTtsService.class);
    private static final int MAX_TTS_CHARS = 4000;
    private static final Set<String> SUPPORTED_VOICES = Set.of(
        "alloy", "ash", "ballad", "coral", "echo", "fable", "nova", "onyx", "sage", "shimmer", "verse"
    );

    private static final String DEFAULT_INSTRUCTIONS =
        "Speak in a warm, friendly, affectionate, natural female voice—like a close friend who genuinely cares " +
        "and is always glad to talk. Use relaxed conversational pacing, gentle warmth, and natural human inflection, " +
        "never robotic, stiff, or overly formal.";

    private final RestTemplate restTemplate;
    private final ObjectMapper objectMapper;

    @Value("${aegis.tts.enabled:true}")
    private boolean enabled;

    @Value("${aegis.tts.endpoint:https://api.openai.com/v1/audio/speech}")
    private String endpoint;

    @Value("${aegis.tts.api-key:${OPENAI_API_KEY:}}")
    private String ttsApiKey;

    @Value("${aegis.tts.model:gpt-4o-mini-tts}")
    private String model;

    @Value("${aegis.tts.voice:nova}")
    private String defaultVoice;

    @Value("${aegis.tts.speed:1.0}")
    private double speed;

    @Value("${aegis.tts.instructions:" + DEFAULT_INSTRUCTIONS + "}")
    private String instructions;

    @Value("${aegis.model.primary.endpoint:}")
    private String primaryEndpoint;

    @Value("${aegis.model.primary.api-key:}")
    private String primaryApiKey;

    public OpenAiTtsService(RestTemplate restTemplate, ObjectMapper objectMapper) {
        this.restTemplate = restTemplate;
        this.objectMapper = objectMapper;
    }

    public boolean isConfigured() {
        return enabled && resolveApiKey() != null;
    }

    public String getModel() {
        return model;
    }

    public String getDefaultVoice() {
        return normalizeVoice(defaultVoice);
    }

    /**
     * Synthesizes MP3 audio bytes for the supplied text using OpenAI TTS.
     */
    public byte[] synthesizeSpeech(String rawText, String requestedVoice) {
        String apiKey = resolveApiKey();
        if (!enabled || apiKey == null) {
            throw new TtsNotConfiguredException("OpenAI TTS API key is not configured.");
        }

        String cleaned = cleanForSpeech(rawText);
        if (cleaned.isEmpty()) {
            throw new IllegalArgumentException("Text for speech synthesis cannot be empty.");
        }
        if (cleaned.length() > MAX_TTS_CHARS) {
            cleaned = cleaned.substring(0, MAX_TTS_CHARS);
        }

        String resolvedVoice = normalizeVoice(requestedVoice != null && !requestedVoice.isBlank() ? requestedVoice : defaultVoice);
        String activeModel = (model != null && !model.isBlank()) ? model.trim() : "gpt-4o-mini-tts";

        try {
            return callOpenAiSpeech(apiKey, activeModel, resolvedVoice, cleaned, activeModel.contains("gpt-4o"));
        } catch (HttpClientErrorException ex) {
            // If gpt-4o-mini-tts is unsupported on an older key/proxy, fall back transparently to tts-1
            if (!"tts-1".equalsIgnoreCase(activeModel) && (ex.getStatusCode().value() == 400 || ex.getStatusCode().value() == 404)) {
                logger.warn("Primary TTS model '{}' returned {}, falling back to tts-1", activeModel, ex.getStatusCode());
                String fallbackVoice = Set.of("alloy", "echo", "fable", "onyx", "nova", "shimmer").contains(resolvedVoice)
                    ? resolvedVoice
                    : "nova";
                return callOpenAiSpeech(apiKey, "tts-1", fallbackVoice, cleaned, false);
            }
            int code = ex.getStatusCode().value();
            String reason = switch (code) {
                case 401 -> "OpenAI API key was rejected (401 Unauthorized).";
                case 429 -> "OpenAI API quota or rate limit exceeded (429).";
                case 403 -> "OpenAI API access denied (403).";
                default -> "OpenAI TTS request failed with HTTP " + code + ".";
            };
            throw new TtsSynthesisException(reason, ex);
        } catch (Exception ex) {
            throw new TtsSynthesisException("OpenAI TTS request failed: " + ex.getMessage(), ex);
        }
    }

    private byte[] callOpenAiSpeech(String apiKey, String modelName, String voice, String input, boolean includeInstructions) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setAccept(List.of(MediaType.valueOf("audio/mpeg")));
        headers.setBearerAuth(apiKey);

        ObjectNode body = objectMapper.createObjectNode();
        body.put("model", modelName);
        body.put("input", input);
        body.put("voice", voice);
        body.put("response_format", "mp3");
        body.put("speed", Math.max(0.25, Math.min(4.0, speed)));

        if (includeInstructions && instructions != null && !instructions.isBlank()) {
            body.put("instructions", instructions.trim());
        }

        HttpEntity<String> entity = new HttpEntity<>(body.toString(), headers);
        ResponseEntity<byte[]> response = restTemplate.postForEntity(endpoint.trim(), entity, byte[].class);

        byte[] audioBytes = response.getBody();
        if (audioBytes == null || audioBytes.length == 0) {
            throw new TtsSynthesisException("OpenAI TTS returned empty audio payload.");
        }
        return audioBytes;
    }

    String resolveApiKey() {
        if (ttsApiKey != null && !ttsApiKey.isBlank()
            && !ttsApiKey.trim().startsWith("AIza")
            && !ttsApiKey.trim().startsWith("AQ.")) {
            return ttsApiKey.trim();
        }
        if (primaryApiKey != null && !primaryApiKey.isBlank()) {
            String trimmed = primaryApiKey.trim();
            boolean looksOpenAi = trimmed.startsWith("sk-")
                || (primaryEndpoint != null && primaryEndpoint.toLowerCase().contains("api.openai.com"));
            if (looksOpenAi && !trimmed.startsWith("AIza") && !trimmed.startsWith("AQ.")) {
                return trimmed;
            }
        }
        return null;
    }

    private String normalizeVoice(String voice) {
        if (voice == null || voice.isBlank()) {
            return "nova";
        }
        String lower = voice.trim().toLowerCase();
        return SUPPORTED_VOICES.contains(lower) ? lower : "nova";
    }

    private String cleanForSpeech(String raw) {
        if (raw == null) return "";
        return raw
            .replaceAll("```[\\s\\S]*?```", "")
            .replaceAll("`([^`]+)`", "$1")
            .replaceAll("\\[([^\\]]+)\\]\\([^)]+\\)", "$1")
            .replaceAll("https?://\\S+", "")
            .replaceAll("(?m)^#{1,6}\\s+", "")
            .replaceAll("[*_]{1,3}", "")
            .replaceAll("\\s+", " ")
            .trim();
    }

    public static class TtsNotConfiguredException extends RuntimeException {
        public TtsNotConfiguredException(String message) {
            super(message);
        }
    }

    public static class TtsSynthesisException extends RuntimeException {
        public TtsSynthesisException(String message) {
            super(message);
        }
        public TtsSynthesisException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
