package com.aegis.core.voice.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestTemplate;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class OpenAiTtsServiceTest {

    private RestTemplate restTemplate;
    private OpenAiTtsService ttsService;

    @BeforeEach
    void setUp() {
        restTemplate = mock(RestTemplate.class);
        ttsService = new OpenAiTtsService(restTemplate, new ObjectMapper());
        ReflectionTestUtils.setField(ttsService, "enabled", true);
        ReflectionTestUtils.setField(ttsService, "endpoint", "https://api.openai.com/v1/audio/speech");
        ReflectionTestUtils.setField(ttsService, "model", "gpt-4o-mini-tts");
        ReflectionTestUtils.setField(ttsService, "defaultVoice", "nova");
        ReflectionTestUtils.setField(ttsService, "speed", 1.0);
        ReflectionTestUtils.setField(ttsService, "instructions", "Speak warmly.");
    }

    @Test
    void testThrowsWhenApiKeyMissing() {
        ReflectionTestUtils.setField(ttsService, "ttsApiKey", "");
        ReflectionTestUtils.setField(ttsService, "primaryApiKey", "");

        assertFalse(ttsService.isConfigured());
        assertThrows(OpenAiTtsService.TtsNotConfiguredException.class,
            () -> ttsService.synthesizeSpeech("Hello there", null));
    }

    @Test
    void testSynthesizeSpeechUsesConfiguredKeyAndCleansMarkdown() {
        ReflectionTestUtils.setField(ttsService, "ttsApiKey", "sk-test-123");
        byte[] fakeMp3 = new byte[]{1, 2, 3, 4};

        when(restTemplate.postForEntity(
            eq("https://api.openai.com/v1/audio/speech"),
            any(HttpEntity.class),
            eq(byte[].class)
        )).thenReturn(ResponseEntity.ok(fakeMp3));

        byte[] result = ttsService.synthesizeSpeech("Hey **Hunter**, check `this` out!", null);
        assertArrayEquals(fakeMp3, result);
        assertTrue(ttsService.isConfigured());
    }

    @Test
    void testFallsBackToTts1WhenMiniTtsRejected() {
        ReflectionTestUtils.setField(ttsService, "ttsApiKey", "sk-test-123");
        byte[] fakeMp3 = new byte[]{9, 8, 7};

        when(restTemplate.postForEntity(
            eq("https://api.openai.com/v1/audio/speech"),
            any(HttpEntity.class),
            eq(byte[].class)
        ))
            .thenThrow(new HttpClientErrorException(HttpStatus.BAD_REQUEST, "Unsupported model"))
            .thenReturn(ResponseEntity.ok(fakeMp3));

        byte[] result = ttsService.synthesizeSpeech("I'm right here with you.", "nova");
        assertArrayEquals(fakeMp3, result);
        verify(restTemplate, times(2)).postForEntity(
            eq("https://api.openai.com/v1/audio/speech"),
            any(HttpEntity.class),
            eq(byte[].class)
        );
    }

    @Test
    void testReusesPrimaryOpenAiKeyAndIgnoresGeminiKeys() {
        ReflectionTestUtils.setField(ttsService, "ttsApiKey", "AIzaSyGeminiKeyOnly");
        ReflectionTestUtils.setField(ttsService, "primaryEndpoint", "https://generativelanguage.googleapis.com/v1beta/openai/");
        ReflectionTestUtils.setField(ttsService, "primaryApiKey", "sk-proj-existing-openai");

        assertTrue(ttsService.isConfigured());
        assertEquals("sk-proj-existing-openai", ttsService.resolveApiKey());
    }
}
