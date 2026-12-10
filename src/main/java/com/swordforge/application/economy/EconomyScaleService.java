package com.swordforge.application.economy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.swordforge.application.weapon.WeaponCatalogService;
import com.swordforge.domain.weapon.WeaponDefinition;
import com.swordforge.domain.weapon.WeaponIds;
import jakarta.annotation.PostConstruct;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Gold income pace (data/economy.json, 2026-12-11 balance). {@code secondsPerEnhanceAnchors} are the target seconds
 * of region-1 idle to earn one enhance of a slot; slots between anchors are geometric interpolation and slots
 * before the first anchor keep the plan/08 pace. The gold scale of a slot is
 * {@code min(1, enhance cost / (attack × target seconds))}: income per second still rises with the sword, the time
 * to the next enhance grows. Every gold income — idle, minigames, missions, attendance, raid chests, codex cells —
 * goes through {@link #scaleGold}. Costs and attack stay as plan/08. scripts/simulate_balance.py uses the same rule.
 */
@Service
public class EconomyScaleService {

    private final ObjectMapper objectMapper;
    private final WeaponCatalogService weaponCatalogService;
    private final com.swordforge.application.enhance.EnhanceCostService enhanceCostService;
    private final Map<String, Double> scaleBySlot = new HashMap<>();

    public EconomyScaleService(ObjectMapper objectMapper, WeaponCatalogService weaponCatalogService,
                               com.swordforge.application.enhance.EnhanceCostService enhanceCostService) {
        this.objectMapper = objectMapper;
        this.weaponCatalogService = weaponCatalogService;
        this.enhanceCostService = enhanceCostService;
    }

    @PostConstruct
    void load() {
        try (InputStream in = new ClassPathResource("data/economy.json").getInputStream()) {
            JsonNode anchors = objectMapper.readTree(in).path("secondsPerEnhanceAnchors");
            List<WeaponDefinition> slots = weaponCatalogService.findAllSlots();
            List<String> order = new ArrayList<>();
            for (WeaponDefinition slot : slots) {
                order.add(slot.id());
            }
            List<int[]> idx = new ArrayList<>();
            List<Double> values = new ArrayList<>();
            anchors.fieldNames().forEachRemaining(name -> {
                int i = order.indexOf(name);
                if (i < 0) {
                    throw new IllegalStateException("economy.json anchor is not a slot: " + name);
                }
                idx.add(new int[]{i});
                values.add(anchors.path(name).asDouble());
            });
            int first = idx.stream().mapToInt(a -> a[0]).min().orElse(order.size());
            for (int i = 0; i < order.size(); i++) {
                WeaponDefinition slot = slots.get(i);
                long cost = enhanceCostService.findCost(slot.id());
                double scale = 1.0;
                if (i >= first && cost > 0) {
                    double seconds = interpolate(i, idx, values);
                    scale = Math.min(1.0, cost / (slot.attackPower() * seconds));
                }
                scaleBySlot.put(slot.id(), scale);
            }
        } catch (IOException ex) {
            throw new IllegalStateException("failed to load economy.json", ex);
        }
    }
    private static double interpolate(int i, List<int[]> idx, List<Double> values) {
        int first = 0;
        int last = 0;
        for (int k = 0; k < idx.size(); k++) {
            if (idx.get(k)[0] < idx.get(first)[0]) first = k;
            if (idx.get(k)[0] > idx.get(last)[0]) last = k;
        }
        if (i <= idx.get(first)[0]) return values.get(first);
        if (i >= idx.get(last)[0]) return values.get(last);
        int lo = first;
        int hi = last;
        for (int k = 0; k < idx.size(); k++) {
            int at = idx.get(k)[0];
            if (at <= i && at >= idx.get(lo)[0]) lo = k;
            if (at >= i && at <= idx.get(hi)[0]) hi = k;
        }
        int a = idx.get(lo)[0];
        int b = idx.get(hi)[0];
        if (a == b) return values.get(lo);
        double va = values.get(lo);
        double vb = values.get(hi);
        return va * Math.pow(vb / va, (double) (i - a) / (b - a));
    }

    /** The scale of a sword (lineage ids read by their slot). */
    public double scale(String weaponId) {
        return scaleBySlot.getOrDefault(WeaponIds.slotOf(weaponCatalogService.findById(weaponId).id()), 1.0);
    }

    /** gold × the sword's scale, rounded down. */
    public long scaleGold(long gold, String weaponId) {
        return gold <= 0 ? gold : (long) Math.floor(gold * scale(weaponId));
    }
}
