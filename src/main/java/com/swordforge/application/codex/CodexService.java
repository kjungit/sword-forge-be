package com.swordforge.application.codex;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.swordforge.application.economy.EconomyLogService;
import com.swordforge.application.enhance.EnhanceCostService;
import com.swordforge.application.form.FormService;
import com.swordforge.application.save.PlayerSaveService;
import com.swordforge.application.weapon.WeaponCatalogService;
import com.swordforge.domain.codex.CodexEntryEntity;
import com.swordforge.domain.codex.CodexEntryRepository;
import com.swordforge.domain.codex.CodexMilestoneEntity;
import com.swordforge.domain.codex.CodexMilestoneRepository;
import com.swordforge.domain.codex.CodexRewards;
import com.swordforge.domain.save.PlayerSaveData;
import com.swordforge.domain.weapon.WeaponDefinition;
import com.swordforge.domain.weapon.WeaponIds;
import com.swordforge.domain.weapon.WeaponInstance;
import jakarta.annotation.PostConstruct;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.io.InputStream;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 도감 (plan/02): sword × form cells (80 per lineage, 240 in all). A cell is registered the first time the
 * player gets that sword in that form (form rolls, plus the swords already owned or discovered when the codex
 * is first read). Rewards are claimed from the codex screen: per cell (by form) and per lineage milestone
 * (25/50/75/100%). Permanent bonuses: raid attack per completed sword, idle gold for a full lineage,
 * exchange discount per grade bundle (all base swords of one lineage and grade); none touch enhance chances.
 */
@Service
public class CodexService {

    private static final List<String> LINEAGES = List.of("jade", "ember", "thunder");

    private final CodexEntryRepository entryRepository;
    private final CodexMilestoneRepository milestoneRepository;
    private final PlayerSaveService playerSaveService;
    private final WeaponCatalogService weaponCatalogService;
    private final FormService formService;
    private final EnhanceCostService enhanceCostService;
    private final EconomyLogService economyLogService;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private CodexRewards rewards;

    @org.springframework.beans.factory.annotation.Autowired
    private com.swordforge.application.economy.EconomyScaleService economyScaleService;

    public CodexService(CodexEntryRepository entryRepository, CodexMilestoneRepository milestoneRepository,
                        PlayerSaveService playerSaveService, WeaponCatalogService weaponCatalogService,
                        FormService formService, EnhanceCostService enhanceCostService,
                        EconomyLogService economyLogService, ObjectMapper objectMapper, Clock clock) {
        this.entryRepository = entryRepository;
        this.milestoneRepository = milestoneRepository;
        this.playerSaveService = playerSaveService;
        this.weaponCatalogService = weaponCatalogService;
        this.formService = formService;
        this.enhanceCostService = enhanceCostService;
        this.economyLogService = economyLogService;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    @PostConstruct
    void load() {
        try (InputStream in = new ClassPathResource("data/codex.json").getInputStream()) {
            rewards = objectMapper.readValue(in, CodexRewards.class);
        } catch (IOException ex) {
            throw new IllegalStateException("failed to load codex rewards", ex);
        }
    }

    public CodexRewards rewards() {
        return rewards;
    }

    /** Registers a cell if it is new. */
    @Transactional
    public boolean register(String userId, String weaponId, String form) {
        String id = weaponCatalogService.findById(weaponId).id();
        String f = form == null ? WeaponInstance.FORM_BASE : form;
        String key = CodexEntryEntity.keyOf(userId, id, f);
        if (entryRepository.existsById(key)) {
            return false;
        }
        entryRepository.save(new CodexEntryEntity(userId, id, f, clock.instant()));
        return true;
    }

    /** Swords already owned, and discovered ids as base, count as obtained (saves from before the codex). */
    @Transactional
    public void sync(String userId) {
        PlayerSaveData save = playerSaveService.getOrCreate(userId);
        Set<String> known = new HashSet<>();
        for (CodexEntryEntity entry : entryRepository.findByUserId(userId)) {
            known.add(entry.getWeaponId() + "/" + entry.getForm());
        }
        List<String[]> cells = new ArrayList<>();
        for (WeaponInstance sword : save.weapons()) {
            cells.add(new String[]{sword.weaponId(), sword.form()});
        }
        for (String discovered : save.discoveredWeaponIds()) {
            cells.add(new String[]{discovered, WeaponInstance.FORM_BASE});
        }
        for (String[] cell : cells) {
            if (!weaponCatalogService.exists(cell[0])) {
                continue;
            }
            String id = weaponCatalogService.findById(cell[0]).id();
            if (known.add(id + "/" + cell[1])) {
                entryRepository.save(new CodexEntryEntity(userId, id, cell[1], clock.instant()));
            }
        }
    }

    @Transactional
    public CodexStatus status(String userId) {
        sync(userId);
        return build(userId);
    }

    /** Permanent bonuses without syncing (for idle income and the like). */
    public Bonuses bonuses(String userId) {
        return build(userId).bonuses();
    }

    @Transactional
    public Claim claimEntry(String userId, String weaponId, String form) {
        sync(userId);
        String id = weaponCatalogService.findById(weaponId).id();
        CodexEntryEntity entry = entryRepository.findById(CodexEntryEntity.keyOf(userId, id, form))
                .orElseThrow(() -> new IllegalArgumentException("codex cell not obtained yet: " + id + " " + form));
        if (entry.isClaimed()) {
            throw new IllegalArgumentException("codex reward already claimed: " + id + " " + form);
        }
        Reward reward = entryReward(id, form);
        entry.setClaimed(true);
        entryRepository.save(entry);
        return grant(userId, "codex_entry", id + "/" + form, reward, 0);
    }

    @Transactional
    public Claim claimMilestone(String userId, String milestoneId) {
        CodexStatus status = status(userId);
        MilestoneStatus milestone = status.lineages().stream()
                .flatMap(l -> l.milestones().stream())
                .filter(m -> m.id().equals(milestoneId))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("unknown codex milestone: " + milestoneId));
        if (!milestone.reached()) {
            throw new IllegalArgumentException("codex milestone not reached: " + milestoneId);
        }
        if (milestone.claimed()) {
            throw new IllegalArgumentException("codex reward already claimed: " + milestoneId);
        }
        milestoneRepository.save(new CodexMilestoneEntity(userId, milestoneId, clock.instant()));
        return grant(userId, "codex_milestone", milestoneId, new Reward(0L, milestone.items()), milestone.storageSlots());
    }

    /** Claims every waiting cell and milestone reward at once. */
    @Transactional
    public Claim claimAll(String userId) {
        sync(userId);
        long gold = 0;
        Map<String, Integer> items = new LinkedHashMap<>();
        int count = 0;
        int slots = 0;
        for (CodexEntryEntity entry : entryRepository.findByUserId(userId)) {
            if (entry.isClaimed()) {
                continue;
            }
            Reward reward = entryReward(entry.getWeaponId(), entry.getForm());
            gold += reward.gold();
            reward.items().forEach((k, v) -> items.merge(k, v, Integer::sum));
            entry.setClaimed(true);
            entryRepository.save(entry);
            count++;
        }
        for (LineageProgress lineage : build(userId).lineages()) {
            for (MilestoneStatus milestone : lineage.milestones()) {
                if (milestone.reached() && !milestone.claimed()) {
                    milestoneRepository.save(new CodexMilestoneEntity(userId, milestone.id(), clock.instant()));
                    milestone.items().forEach((k, v) -> items.merge(k, v, Integer::sum));
                    slots += milestone.storageSlots();
                    count++;
                }
            }
        }
        if (count == 0) {
            throw new IllegalArgumentException("no codex reward to claim");
        }
        Claim claim = grant(userId, "codex_all", "all", new Reward(gold, items), slots);
        return new Claim(claim.gold(), claim.items(), count, claim.storageSlots(), claim.storageCapacity());
    }

    /** Gold (the slot's enhance cost × the form's multiplier) and items for one cell. */
    public Reward entryReward(String weaponId, String form) {
        CodexRewards.EntryReward reward = rewards.entryRewards().getOrDefault(form, rewards.entryRewards().get(WeaponInstance.FORM_BASE));
        long gold = 0;
        if (reward.goldCostMultiplier() > 0) {
            long cost;
            try {
                cost = enhanceCostService.findCost(weaponId);
            } catch (IllegalArgumentException ex) {
                cost = 0;
            }
            gold = economyScaleService.scaleGold((long) Math.floor(cost * reward.goldCostMultiplier()), weaponId);
        }
        return new Reward(gold, reward.items());
    }

    private Claim grant(String userId, String type, String reference, Reward reward, int storageSlots) {
        PlayerSaveData updated = playerSaveService.mutate(userId, save -> {
            PlayerSaveData next = save;
            if (storageSlots > 0) {
                next = next.withStorage(next.storage().withBonusSlots(next.storage().bonusSlots() + storageSlots));
            }
            if (reward.gold() > 0) {
                next = next.withMaterials(playerSaveService.mergeMaterials(next.materials(),
                        Map.of(PlayerSaveService.GOLD_MATERIAL_ID, reward.gold())));
            }
            if (!reward.items().isEmpty()) {
                Map<String, Integer> items = new LinkedHashMap<>(next.specialItems());
                reward.items().forEach((k, v) -> items.merge(k, v, Integer::sum));
                next = next.withSpecialItems(Map.copyOf(items));
            }
            return next;
        });
        if (reward.gold() > 0) {
            economyLogService.logMaterialDeltas(userId, type, reference, Map.of(PlayerSaveService.GOLD_MATERIAL_ID, reward.gold()),
                    updated.materials(), Map.of("reference", reference));
        }
        if (!reward.items().isEmpty()) {
            economyLogService.logSpecialItemDeltas(userId, type, reference, reward.items(), updated.specialItems(),
                    Map.of("reference", reference));
        }
        return new Claim(reward.gold(), reward.items(), 1, storageSlots,
                com.swordforge.application.weapon.StorageCapacityService.capacityOf(updated.storage()));
    }

    private CodexStatus build(String userId) {
        List<CodexEntryEntity> entries = entryRepository.findByUserId(userId);
        Set<String> cells = new HashSet<>();
        for (CodexEntryEntity entry : entries) {
            cells.add(entry.getWeaponId() + "/" + entry.getForm());
        }
        Set<String> claimedMilestones = new HashSet<>();
        for (CodexMilestoneEntity m : milestoneRepository.findByUserId(userId)) {
            claimedMilestones.add(m.getMilestoneId());
        }
        List<LineageProgress> lineages = new ArrayList<>();
        int completedSwords = 0;
        double idleGold = 0;
        List<String> bundles = new ArrayList<>();
        for (String lineage : LINEAGES) {
            int total = 0;
            int registered = 0;
            Map<String, int[]> bundle = new HashMap<>();   // grade -> {base registered, swords}
            for (WeaponDefinition weapon : weaponCatalogService.findByLineage(lineage)) {
                List<String> forms = formService.formsFor(weapon.grade());
                int got = 0;
                for (String form : forms) {
                    if (cells.contains(weapon.id() + "/" + form)) got++;
                }
                total += forms.size();
                registered += got;
                if (got == forms.size()) completedSwords++;
                int[] b = bundle.computeIfAbsent(weapon.grade().code(), k -> new int[2]);
                b[1]++;
                if (cells.contains(weapon.id() + "/" + WeaponInstance.FORM_BASE)) b[0]++;
            }
            for (Map.Entry<String, int[]> b : bundle.entrySet()) {
                if (b.getValue()[0] == b.getValue()[1]) bundles.add(lineage + "_" + b.getKey());
            }
            List<MilestoneStatus> milestones = new ArrayList<>();
            for (CodexRewards.Milestone m : rewards.lineageMilestones()) {
                int need = (int) Math.ceil(total * m.percent() / 100.0);
                String id = lineage + "_" + m.percent();
                boolean reached = registered >= need;
                if (reached && m.idleGoldPercent() != null) idleGold += m.idleGoldPercent();
                milestones.add(new MilestoneStatus(id, m.percent(), need, reached, claimedMilestones.contains(id),
                        m.items(), m.idleGoldPercent(), m.storageSlots() == null ? 0 : m.storageSlots()));
            }
            lineages.add(new LineageProgress(lineage, registered, total, milestones));
        }
        List<EntryView> views = entries.stream()
                .map(e -> new EntryView(e.getWeaponId(), e.getForm(), e.getFirstAt().toString(), e.isClaimed(),
                        entryReward(e.getWeaponId(), e.getForm())))
                .toList();
        int waiting = (int) entries.stream().filter(e -> !e.isClaimed()).count()
                + (int) lineages.stream().flatMap(l -> l.milestones().stream()).filter(m -> m.reached() && !m.claimed()).count();
        Bonuses bonuses = new Bonuses(
                Math.min(rewards.caps().raidAttackPercent(), completedSwords * rewards.swordCompleteRaidAttackPercent()),
                Math.min(rewards.caps().idleGoldPercent(), idleGold),
                rewards.gradeBundleExchangeDiscount(), bundles, completedSwords);
        return new CodexStatus(lineages, views, waiting, bonuses);
    }

    public record CodexStatus(List<LineageProgress> lineages, List<EntryView> entries, int claimable, Bonuses bonuses) {
    }

    public record LineageProgress(String lineage, int registered, int total, List<MilestoneStatus> milestones) {
    }

    public record MilestoneStatus(String id, int percent, int need, boolean reached, boolean claimed,
                                  Map<String, Integer> items, Double idleGoldPercent, int storageSlots) {
    }

    public record EntryView(String weaponId, String form, String firstAt, boolean claimed, Reward reward) {
    }

    public record Reward(long gold, Map<String, Integer> items) {
    }

    /** storageSlots: slots added by this claim; storageCapacity: the capacity after it. */
    public record Claim(long gold, Map<String, Integer> items, int count, int storageSlots, int storageCapacity) {
    }

    /** exchangeDiscountBundles: "{lineage}_{grade}" whose exchange costs are lower by exchangeDiscount. */
    public record Bonuses(double raidAttackPercent, double idleGoldPercent, double exchangeDiscount,
                          List<String> exchangeDiscountBundles, int completedSwords) {
    }
}
