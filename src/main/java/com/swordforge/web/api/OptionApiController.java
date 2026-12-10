package com.swordforge.web.api;

import com.swordforge.application.option.OptionCatalogService;
import com.swordforge.application.option.OptionService;
import com.swordforge.application.save.PlayerSaveService;
import com.swordforge.common.api.ApiResponse;
import com.swordforge.common.security.RequestUserGuard;
import com.swordforge.domain.option.SwordOptionCatalog;
import com.swordforge.domain.weapon.Grade;
import com.swordforge.domain.weapon.WeaponIds;
import com.swordforge.domain.weapon.WeaponInstance;
import com.swordforge.web.dto.OptionLockRequest;
import com.swordforge.web.dto.OptionRefineRequest;
import com.swordforge.web.dto.OptionSwordRequest;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Sword options (plan/03): the public rule table, one sword's lines with their next refine, and the actions. */
@RestController
@RequestMapping("/api/v1/options")
public class OptionApiController {

    private final OptionCatalogService optionCatalogService;
    private final OptionService optionService;
    private final PlayerSaveService playerSaveService;
    private final RequestUserGuard requestUserGuard;
    private final com.swordforge.application.option.EssenceService essenceService;

    public OptionApiController(OptionCatalogService optionCatalogService, OptionService optionService,
                               PlayerSaveService playerSaveService, RequestUserGuard requestUserGuard,
                               com.swordforge.application.option.EssenceService essenceService) {
        this.essenceService = essenceService;
        this.optionCatalogService = optionCatalogService;
        this.optionService = optionService;
        this.playerSaveService = playerSaveService;
        this.requestUserGuard = requestUserGuard;
    }

    /** The option table: ranges, line counts, refine chances and costs (probability disclosure). */
    @GetMapping
    public ApiResponse<SwordOptionCatalog> catalog() {
        return ApiResponse.ok(optionCatalogService.catalog());
    }

    /** One sword's lines, each with the cost and chance of its next refine (null at the max level). */
    @GetMapping("/sword")
    public ApiResponse<SwordOptions> sword(@RequestParam String userId, @RequestParam long instanceId) {
        requestUserGuard.requireSelfOrAdmin(userId);
        return ApiResponse.ok(view(userId, playerSaveService.getOrCreate(userId).require(instanceId)));
    }

    @PostMapping("/refine")
    public ApiResponse<RefineResponse> refine(@Valid @RequestBody OptionRefineRequest request) {
        requestUserGuard.requireSelfOrAdmin(request.userId());
        OptionService.RefineResult r = optionService.refine(request.userId(), request.instanceId(), request.line(), null);
        return ApiResponse.ok(new RefineResponse(r.success(), r.line(), r.optionId(), r.levelBefore(), r.levelAfter(),
                r.successRate(), view(request.userId(), r.sword())));
    }

    @PostMapping("/reroll")
    public ApiResponse<SwordOptions> reroll(@Valid @RequestBody OptionSwordRequest request) {
        requestUserGuard.requireSelfOrAdmin(request.userId());
        return ApiResponse.ok(view(request.userId(), optionService.reroll(request.userId(), request.instanceId()).sword()));
    }

    @PostMapping("/lock")
    public ApiResponse<SwordOptions> lock(@Valid @RequestBody OptionLockRequest request) {
        requestUserGuard.requireSelfOrAdmin(request.userId());
        return ApiResponse.ok(view(request.userId(), optionService.lock(request.userId(), request.instanceId(), request.line(),
                request.locked()).sword()));
    }

    @PostMapping("/awaken")
    public ApiResponse<SwordOptions> awaken(@Valid @RequestBody OptionSwordRequest request) {
        requestUserGuard.requireSelfOrAdmin(request.userId());
        return ApiResponse.ok(view(request.userId(), optionService.awaken(request.userId(), request.instanceId()).sword()));
    }

    /** 검혼 정수 the player holds (value shown for the grade it came from). */
    @GetMapping("/essences")
    public ApiResponse<List<com.swordforge.application.option.EssenceService.EssenceView>> essences(@RequestParam String userId) {
        requestUserGuard.requireSelfOrAdmin(userId);
        return ApiResponse.ok(essenceService.list(userId));
    }

    /** 검혼 이식서: puts an essence's option on a sword (a free line, or replaces {@code line}). */
    @PostMapping("/graft")
    public ApiResponse<SwordOptions> graft(@Valid @RequestBody com.swordforge.web.dto.EssenceGraftRequest request) {
        requestUserGuard.requireSelfOrAdmin(request.userId());
        return ApiResponse.ok(view(request.userId(), essenceService.graft(request.userId(), request.essenceId(), request.instanceId(),
                request.line()).sword()));
    }

    private SwordOptions view(String userId, WeaponInstance sword) {
        Grade grade = Grade.from(WeaponIds.slotOf(sword.weaponId()).split("_")[0]);
        List<Line> lines = new ArrayList<>();
        for (Map<String, Object> line : sword.options()) {
            SwordOptionCatalog.Definition definition = optionCatalogService.find(OptionCatalogService.idOf(line));
            int level = OptionCatalogService.levelOf(line);
            OptionService.RefineQuote next = optionService.quote(userId, sword.weaponId(), level);
            Map<String, Object> nextLevel = Map.of(OptionCatalogService.LEVEL, level + 1,
                    OptionCatalogService.ROLL, OptionCatalogService.rollOf(line), OptionCatalogService.ID, definition.id());
            lines.add(new Line(definition.id(), definition.nameKo(), definition.effect(), definition.unit(),
                    optionCatalogService.valueOf(line, grade, sword.form()), level, OptionCatalogService.lockedOf(line),
                    next == null ? null : optionCatalogService.valueOf(nextLevel, grade, sword.form()), next));
        }
        long locked = lines.stream().filter(Line::locked).count();
        return new SwordOptions(sword.instanceId(), sword.weaponId(), lines,
                optionCatalogService.maxLines(grade, sword.form()), locked + 1 < lines.size());
    }

    public record SwordOptions(long instanceId, String weaponId, List<Line> lines, int maxLines, boolean canLockMore) {
    }

    public record Line(String id, String nameKo, String effect, String unit, double value, int level, boolean locked,
                       Double nextValue, OptionService.RefineQuote next) {
    }

    public record RefineResponse(boolean success, int line, String optionId, int levelBefore, int levelAfter,
                                 double successRate, SwordOptions sword) {
    }
}
