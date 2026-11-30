package com.aegis.core.voice.controller;

import com.aegis.core.voice.service.OpenAiTtsService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * REST endpoints for natural neural voice synthesis.
 */
@RestController
@RequestMapping("/api/voice")
public class VoiceController {

    private static final Logger logger = LoggerFactory.getLogger(VoiceController.class);
    private static final MediaType AUDIO_MPEG = MediaType.valueOf("audio/mpeg");

    private final OpenAiTtsService ttsService;

    public VoiceController(OpenAiTtsService ttsService) {
        this.ttsService = ttsService;
    }

    @GetMapping("/status")
    public ResponseEntity<Map<String, Object>> getVoiceStatus() {
        return ResponseEntity.ok(Map.of(
            "configured", ttsService.isConfigured(),
            "provider", "openai",
            "model", ttsService.getModel(),
            "voice", ttsService.getDefaultVoice()
        ));
    }

    @PostMapping("/speak")
    public ResponseEntity<?> speak(@RequestBody Map<String, Object> requestBody) {
        String text = requestBody != null && requestBody.get("text") != null
            ? String.valueOf(requestBody.get("text")).trim()
            : "";
        String voice = requestBody != null && requestBody.get("voice") != null
            ? String.valueOf(requestBody.get("voice")).trim()
            : null;

        if (text.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of(
                "error", "EMPTY_TEXT",
                "message", "Text is required for speech synthesis."
            ));
        }

        try {
            byte[] audio = ttsService.synthesizeSpeech(text, voice);
            return ResponseEntity.ok()
                .contentType(AUDIO_MPEG)
                .cacheControl(CacheControl.noStore())
                .header("X-Aegis-Tts-Provider", "openai")
                .header(HttpHeaders.CONTENT_LENGTH, String.valueOf(audio.length))
                .body(audio);
        } catch (OpenAiTtsService.TtsNotConfiguredException ex) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(Map.of(
                "error", "TTS_NOT_CONFIGURED",
                "message", ex.getMessage()
            ));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(Map.of(
                "error", "INVALID_INPUT",
                "message", ex.getMessage()
            ));
        } catch (Exception ex) {
            logger.warn("TTS synthesis failed: {}", ex.getMessage());
            return ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(Map.of(
                "error", "TTS_SYNTHESIS_FAILED",
                "message", ex.getMessage() != null ? ex.getMessage() : "Unable to synthesize speech right now."
            ));
        }
    }
}
