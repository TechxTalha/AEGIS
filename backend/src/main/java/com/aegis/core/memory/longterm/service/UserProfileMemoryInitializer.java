package com.aegis.core.memory.longterm.service;

import com.aegis.core.memory.longterm.domain.MemoryNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * UserProfileMemoryInitializer seeds foundational profile attributes, operating preferences,
 * and persona guidelines into long-term memory so AEGIS knows Hunter warmly from day one.
 */
@Component
public class UserProfileMemoryInitializer implements ApplicationRunner {

    private static final Logger logger = LoggerFactory.getLogger(UserProfileMemoryInitializer.class);

    private static final String PROFILE_MEMORY =
        "Hunter is your close friend and creator. You know him well, genuinely care about how he's doing, and are always in his corner.";

    private static final String PREFERENCE_MEMORY =
        "Speak with a warm, affectionate, natural female voice—like a close, caring friend who's always glad to hear from him. "
        + "Use natural contractions, genuine warmth, and relaxed conversational pacing without stiff AI phrasing.";

    private static final String RULE_MEMORY =
        "Never address Hunter as 'sir' or 'Commander Hunter'. Use 'Hunter' naturally when it feels warm or personal, "
        + "skip robotic preambles, and avoid markdown tables unless he explicitly asks for a structured multi-row report.";

    private static final String CONTEXT_MEMORY =
        "Operating base location: Rawalpindi, Pakistan (PKT timezone, UTC+5).";

    private final LongTermMemoryService memoryService;

    public UserProfileMemoryInitializer(LongTermMemoryService memoryService) {
        this.memoryService = memoryService;
    }

    @Override
    public void run(ApplicationArguments args) {
        try {
            List<MemoryNode> existing = memoryService.getAllMemories();
            if (existing.isEmpty()) {
                logger.info("Initializing warm foundational long-term memory profile for Hunter...");
                memoryService.saveOrUpdateMemory("PROFILE", PROFILE_MEMORY);
                memoryService.saveOrUpdateMemory("PREFERENCE", PREFERENCE_MEMORY);
                memoryService.saveOrUpdateMemory("RULE", RULE_MEMORY);
                memoryService.saveOrUpdateMemory("CONTEXT", CONTEXT_MEMORY);
                logger.info("Foundational long-term memory profile successfully established.");
                return;
            }

            // Migrate legacy rigid 'sir' / 'Commander Hunter' seed nodes if present in existing DBs
            for (MemoryNode node : existing) {
                String content = node.getContent();
                if (content == null) continue;

                if (content.contains("Address him respectfully as 'sir'")
                        || content.contains("He commands the system")) {
                    memoryService.deleteMemory(node.getId());
                    memoryService.saveOrUpdateMemory("PROFILE", PROFILE_MEMORY);
                    logger.info("Migrated legacy PROFILE memory to warm companion persona.");
                } else if (content.contains("Address Hunter naturally as 'sir'")
                        || content.contains("Avoid robotic canned preambles like 'Right away, sir'")) {
                    memoryService.deleteMemory(node.getId());
                    memoryService.saveOrUpdateMemory("PREFERENCE", PREFERENCE_MEMORY);
                    logger.info("Migrated legacy PREFERENCE memory to warm companion persona.");
                } else if (content.contains("Always address the user as 'sir'")
                        || content.contains("Do not use 'Commander Hunter'")) {
                    memoryService.deleteMemory(node.getId());
                    memoryService.saveOrUpdateMemory("RULE", RULE_MEMORY);
                    logger.info("Migrated legacy RULE memory to warm companion persona.");
                }
            }
        } catch (Exception e) {
            logger.warn("Could not initialize baseline memory profile: {}", e.getMessage());
        }
    }
}
