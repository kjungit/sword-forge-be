package com.swordforge.application.minigame;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** data/minigames.json (copied from art/Assets/Resources/Data/minigames.json): counts, grades, rules, rewards. */
@Service
public class MinigameCatalog {

    private final ObjectMapper objectMapper;
    private JsonNode root;
    private Map<String, JsonNode> games = Map.of();
    private Map<String, MinigameRules> rules = Map.of();

    public MinigameCatalog(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @PostConstruct
    void load() {
        try (InputStream in = new ClassPathResource("data/minigames.json").getInputStream()) {
            root = objectMapper.readTree(in);
        } catch (IOException ex) {
            throw new IllegalStateException("failed to load minigames", ex);
        }
        Map<String, JsonNode> byId = new LinkedHashMap<>();
        root.path("games").forEach(game -> byId.put(game.path("id").asText(), game));
        games = Map.copyOf(byId);
        int fps = root.path("simFps").asInt(60);
        rules = Map.of(
                "slash", new SlashRules(game("slash"), fps),
                "parry", new ParryRules(game("parry")),
                "throw", new ThrowRules(game("throw")),
                "stack", new StackRules(game("stack"))
        );
    }

    public MinigameRules rules(String gameId) {
        MinigameRules found = rules.get(gameId);
        if (found == null) {
            throw new IllegalArgumentException("unknown minigame: " + gameId);
        }
        return found;
    }

    public JsonNode game(String gameId) {
        JsonNode game = games.get(gameId);
        if (game == null) {
            throw new IllegalArgumentException("unknown minigame: " + gameId);
        }
        return game;
    }

    public List<String> gameIds() {
        return List.copyOf(games.keySet());
    }

    public int dailyRewards() {
        return root.path("dailyRewards").asInt(3);
    }

    public int resetHourKst() {
        return root.path("resetHourKst").asInt(5);
    }

    public long sessionTtlSeconds() {
        return root.path("sessionTtlSeconds").asLong(180);
    }

    public boolean failConsumesReward() {
        return root.path("fConsumesReward").asBoolean(false);
    }

    public double minPlaySeconds(String gameId) {
        return game(gameId).path("minPlaySeconds").asDouble(1);
    }

    /** S/A/B/C/F from the score (grades listed high to low). */
    public String gradeOf(int score) {
        for (JsonNode grade : root.path("grades")) {
            if (score >= grade.path("min").asInt()) {
                return grade.path("grade").asText();
            }
        }
        return "F";
    }

    /** Rewards for a grade; F (or a missing grade) has none. */
    public List<RewardSpec> rewards(String gameId, String grade) {
        List<RewardSpec> out = new ArrayList<>();
        for (JsonNode reward : game(gameId).path("rewards").path(grade)) {
            out.add(new RewardSpec(
                    reward.path("type").asText(),
                    reward.path("amount").asDouble(),
                    reward.has("chance") ? reward.path("chance").asDouble() : 1.0
            ));
        }
        return List.copyOf(out);
    }

    public record RewardSpec(String type, double amount, double chance) {
    }
}
