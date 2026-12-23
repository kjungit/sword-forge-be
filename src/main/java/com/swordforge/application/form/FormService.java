package com.swordforge.application.form;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.swordforge.domain.form.FormCatalog;
import com.swordforge.domain.form.FormPityEntity;
import com.swordforge.domain.form.FormPityRepository;
import com.swordforge.domain.form.FormRollLogEntity;
import com.swordforge.domain.form.FormRollLogRepository;
import com.swordforge.domain.weapon.Grade;
import com.swordforge.domain.weapon.WeaponIds;
import com.swordforge.domain.weapon.WeaponInstance;
import jakarta.annotation.PostConstruct;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.io.InputStream;
import java.security.SecureRandom;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Sword forms (plan/02 형태 등급). Every time a sword is obtained — stage enhance success, evolution, exchange,
 * restart — the server rolls its form from the grade's chances. Pity is per account and survives restarts:
 * after {@code grandMisses} rare+ rolls without grand or relic the next is grand; after {@code relicMisses}
 * epic+ rolls without relic the next is relic. Forms never change stage enhance chances, except relic's
 * destruction −2%p.
 */
@Service
public class FormService {

    public static final List<String> ORDER = List.of("base", "refined", "grand", "relic");

    private final ObjectMapper objectMapper;
    private final FormPityRepository pityRepository;
    private final FormRollLogRepository logRepository;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    // every roll registers its codex cell (plan/02 도감); lazy because the codex reads the form table
    @org.springframework.beans.factory.annotation.Autowired
    @org.springframework.context.annotation.Lazy
    private com.swordforge.application.codex.CodexService codexService;
    private FormCatalog catalog;
    private Map<String, FormCatalog.Form> byId = Map.of();

    public FormService(ObjectMapper objectMapper, FormPityRepository pityRepository, FormRollLogRepository logRepository,
                       Clock clock) {
        this.objectMapper = objectMapper;
        this.pityRepository = pityRepository;
        this.logRepository = logRepository;
        this.clock = clock;
    }

    @PostConstruct
    void load() {
        try (InputStream in = new ClassPathResource("data/forms.json").getInputStream()) {
            catalog = objectMapper.readValue(in, FormCatalog.class);
            Map<String, FormCatalog.Form> indexed = new LinkedHashMap<>();
            for (FormCatalog.Form form : catalog.forms()) {
                indexed.put(form.id(), form);
            }
            byId = Map.copyOf(indexed);
        } catch (IOException ex) {
            throw new IllegalStateException("failed to load forms", ex);
        }
    }

    public FormCatalog catalog() {
        return catalog;
    }

    /** The form's effects; unknown ids read as base. */
    public FormCatalog.Form form(String id) {
        return byId.getOrDefault(id == null ? WeaponInstance.FORM_BASE : id, byId.get(WeaponInstance.FORM_BASE));
    }

    /** Forms a sword of this grade can have (normal: base, refined; rare + grand; epic, legendary + relic). */
    public List<String> formsFor(Grade grade) {
        Map<String, Double> chances = catalog.chances().get(grade.code());
        return ORDER.stream().filter(chances::containsKey).toList();
    }

    public boolean allowed(Grade grade, String form) {
        return formsFor(grade).contains(form);
    }

    /** Rolls the form of a sword the player just got, updates pity and logs the roll. */
    @Transactional
    public String roll(String userId, String weaponId, String source) {
        return roll(userId, weaponId, source, null);
    }

    @Transactional
    public String roll(String userId, String weaponId, String source, Double rollOverride) {
        Grade grade = gradeOf(weaponId);
        double r = rollOverride != null ? rollOverride : random.nextDouble();
        String form = WeaponInstance.FORM_BASE;
        double acc = 0;
        for (String id : formsFor(grade)) {
            acc += catalog.chances().get(grade.code()).get(id);
            if (r < acc) {
                form = id;
                break;
            }
        }
        FormPityEntity pity = pityRepository.findById(userId).orElseGet(() -> new FormPityEntity(userId));
        boolean forced = false;
        boolean grandPool = allowed(grade, "grand");
        boolean relicPool = allowed(grade, "relic");
        if (relicPool && !form.equals("relic") && pity.getSinceRelic() + 1 >= catalog.pity().relicMisses()) {
            form = "relic";
            forced = true;
        } else if (grandPool && rank(form) < rank("grand") && pity.getSinceGrand() + 1 >= catalog.pity().grandMisses()) {
            form = "grand";
            forced = true;
        }
        if (grandPool) {
            pity.setSinceGrand(rank(form) >= rank("grand") ? 0 : pity.getSinceGrand() + 1);
        }
        if (relicPool) {
            pity.setSinceRelic(form.equals("relic") ? 0 : pity.getSinceRelic() + 1);
        }
        pityRepository.save(pity);
        logRepository.save(new FormRollLogEntity(userId, WeaponIds.normalize(weaponId), form, source, forced, clock.instant()));
        codexService.register(userId, weaponId, form);
        return form;
    }

    /** Uses a chosen form instead of a roll (형태 지정권); logged, pity untouched. */
    @Transactional
    public String choose(String userId, String weaponId, String form, String source) {
        Grade grade = gradeOf(weaponId);
        if (!allowed(grade, form) || form.equals("relic")) {
            throw new IllegalArgumentException("form cannot be chosen for this sword: " + form);
        }
        logRepository.save(new FormRollLogEntity(userId, WeaponIds.normalize(weaponId), form, source + "_ticket", false, clock.instant()));
        codexService.register(userId, weaponId, form);
        return form;
    }

    public PityStatus pity(String userId) {
        FormPityEntity pity = pityRepository.findById(userId).orElseGet(() -> new FormPityEntity(userId));
        return new PityStatus(pity.getSinceGrand(), catalog.pity().grandMisses(), pity.getSinceRelic(), catalog.pity().relicMisses());
    }

    public List<FormRollLogEntity> history(String userId, int limit) {
        return logRepository.findByUserIdOrderByCreatedAtDesc(userId, PageRequest.of(0, Math.max(1, Math.min(limit, 100))));
    }

    public static int rank(String form) {
        int index = ORDER.indexOf(form);
        return index < 0 ? 0 : index;
    }

    public static Grade gradeOf(String weaponId) {
        return Grade.from(WeaponIds.slotOf(WeaponIds.normalize(weaponId)).split("_")[0]);
    }

    /** sinceGrand of grandMisses: the grand-or-better roll is guaranteed when sinceGrand reaches grandMisses − 1. */
    public record PityStatus(int sinceGrand, int grandMisses, int sinceRelic, int relicMisses) {
    }
}
