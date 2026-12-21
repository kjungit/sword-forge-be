#!/usr/bin/env python3
from __future__ import annotations

import argparse
import csv
import json
import math
import random
import statistics
from collections import Counter
from dataclasses import dataclass
from pathlib import Path
from typing import Dict, List, Optional, Tuple


ROOT = Path(__file__).resolve().parents[1]
WEAPONS_PATH = ROOT / "src/main/resources/data/weapons.json"
ENHANCE_TABLE_PATH = ROOT / "src/main/resources/data/enhance_table.json"
FAILURE_REWARDS_PATH = ROOT / "src/main/resources/data/failure_rewards.json"
EVOLUTION_REQUIREMENTS_PATH = ROOT / "src/main/resources/data/evolution_requirements.json"
PURCHASE_COSTS_PATH = ROOT / "src/main/resources/data/weapon_purchase_costs.json"
WEAPON_SALE_PRICES_PATH = ROOT / "src/main/resources/data/weapon_sale_prices.json"
ENHANCE_COSTS_PATH = ROOT / "src/main/resources/data/enhance_costs.json"
OUTPUT_CSV = ROOT / "outputs/balance_result.csv"
OUTPUT_MD = ROOT / "outputs/balance_summary.md"
MIN_PROFIT_MULTIPLIER = 2.0
GRADE_ORDER = {"normal": 0, "rare": 1, "epic": 2, "legendary": 3}
# Server PlayerSaveService.DEFAULT_STARTING_GOLD: a new save starts with this; mid-game segments start with 0.
DEFAULT_STARTING_GOLD = 100_000
# Server IdleIncomeService: one strike per second, gold per strike = attack x region bonus (+10% per region from 2).
STRIKES_PER_SECOND = 1


# Idle region materials (plan/04 사냥터, 2026-12-08): each hunting region drops its main material over time.
# Main material per region (plan/03 얻는 곳). evolution_fixed_stone and black_jade_heart are not dropped: they come
# from failures, bosses, or making a sword at the exchange and dismantling it.
REGION_MATERIAL = {
    "cracked_iron_piece": 1, "cold_ember_powder": 2, "blue_black_jade_fragment": 3, "grudge_iron_dust": 4,
    "cracked_soul_stone": 5, "abyss_trace": 6, "sealed_stardust": 7, "cataclysm_remnant": 8,
}
MATERIAL_SECONDS = 30   # one region material per this many seconds of idle (server IdleIncomeService, draft)
# 사냥터 (hunting_grounds.json, 2026-12-10): region -> (recommended attack, weakness lineage). Filled in main().
REGION_GROUNDS: Dict[int, Tuple[int, Optional[str]]] = {}
UNDERPOWERED_FLOOR = 0.25
STONE_BREAK_SECONDS = 600   # hunting_grounds.json stoneBreakSeconds
CHEST_MATERIALS = 5         # region material per 봉인석 chest
INTRUDER_MATERIALS_PER_SECOND = 0.2 * 2 / 60   # hunting_grounds.json intruder
FORGE_BONUS = 0.002
REGION_MATERIAL_BY_REGION: Dict[int, str] = {}
# economy.json secondsPerEnhanceAnchors -> per-slot gold scale (server EconomyScaleService). Filled in main().
GOLD_SCALE: Dict[str, float] = {}
CURRENT = {"slot": "normal_01"}


def gold_scale(slot: str) -> float:
    return GOLD_SCALE.get(slot, 1.0)


def interpolate_scales(slot_order: List[str], anchors: Dict[str, float]) -> Dict[str, float]:
    points = sorted((slot_order.index(s), v) for s, v in anchors.items())
    out = {}
    for i, slot in enumerate(slot_order):
        if i <= points[0][0]:
            out[slot] = points[0][1]
            continue
        if i >= points[-1][0]:
            out[slot] = points[-1][1]
            continue
        for (a, va), (b, vb) in zip(points, points[1:]):
            if a <= i <= b:
                out[slot] = va * (vb / va) ** ((i - a) / (b - a))
                break
    return out
# 하루 보상 묶음 (2026-12-11): granted when the simulated clock crosses a day (day 0 included). Filled in main().
DAILY = {"on": False}


def daily_package(day: int, weapon: "Weapon", enhance_costs: Dict[str, int], weapons_by_id: Dict[str, "Weapon"]) -> Counter:
    """One day of play besides idle, by the server's own rules: minigames (4 games x 3 rewarded plays at the
    assumed grade), daily missions (+ weekly every 7th day), attendance (7-day cycle) and 3 raids at the
    strongest boss the sword beats. Gold is the equipped sword's enhance cost x multiplier."""
    out = Counter()
    cost = enhance_costs.get(weapon.id, 0)
    mult = DAILY["minigame_gold"] + DAILY["mission_daily"] + DAILY["attendance"][day % 7]
    if day % 7 == 0:
        mult += DAILY["mission_weekly"]
    out["gold"] += int(cost * mult * gold_scale(weapon.id))
    out[REGION_MATERIAL_BY_REGION[1]] += DAILY["minigame_material"]
    # raids: the strongest boss whose reference sword this sword matches; chests ~ 5 per multiple, max 15
    best = 1
    for region, (ref_attack, _ref_cost) in DAILY["raid_refs"].items():
        if weapon.attack_power >= ref_attack:
            best = max(best, region)
    ref_attack, ref_cost = DAILY["raid_refs"][best]
    ratio = weapon.attack_power / ref_attack
    chests = min(15, 5 * int(ratio)) if ratio >= 1 else max(1, int(5 * ratio))
    out["gold"] += int(DAILY["raid_entries"] * chests * ref_cost * DAILY["chest_gold"] * gold_scale(weapon.id))
    out[REGION_MATERIAL_BY_REGION[best]] += DAILY["raid_entries"] * chests * DAILY["chest_material"]
    return out
WEAKNESS_MATERIAL_BONUS = 0.3


def material_rate(region: int, attack_power: int) -> float:
    """Server HuntingGroundService.materialRate for a jade sword without 수확: weakness ×1.3, below the
    recommended attack in proportion (floor 25%)."""
    if region not in REGION_GROUNDS:
        return 1.0
    recommended, weakness = REGION_GROUNDS[region]
    rate = 1 + WEAKNESS_MATERIAL_BONUS if weakness == "jade" else 1.0
    return rate * max(UNDERPOWERED_FLOOR, min(1.0, attack_power / recommended))


def gold_per_strike(attack_power: int, region: int) -> int:
    """Mirror of IdleIncomeService.goldPerStrike: attack x (10 + region - 1) / 10, rounded down."""
    return attack_power * (10 + region - 1) // 10


@dataclass(frozen=True)
class Weapon:
    id: str
    grade: str
    stage: int
    attack_power: int
    success_rate: float
    fail_rate: float
    failure_reward_group: str
    next_weapon_id: str | None


def load_weapons() -> List[Weapon]:
    raw = json.loads(WEAPONS_PATH.read_text(encoding="utf-8"))
    return [
        Weapon(
            id=item["id"],
            grade=item["grade"],
            stage=item["stage"],
            attack_power=item["attackPower"],
            success_rate=item["successRate"],
            fail_rate=item["failRate"],
            failure_reward_group=item["failureRewardGroup"],
            next_weapon_id=item.get("nextWeaponId"),
        )
        for item in raw
    ]


def load_enhance_table() -> Dict[str, Tuple[float, float]]:
    raw = json.loads(ENHANCE_TABLE_PATH.read_text(encoding="utf-8"))
    return {
        item["weaponId"]: (item["successRate"], item["failRate"])
        for item in raw
    }


def load_enhance_material_costs() -> Dict[str, Dict[str, int]]:
    raw = json.loads(ENHANCE_COSTS_PATH.read_text(encoding="utf-8"))
    return {item["weaponId"]: dict(item.get("materials", {})) for item in raw}


def dismantle_for_material(
    material_id: str,
    needed: int,
    current_weapon_id: str,
    weapon_inventory: Counter,
    materials: Counter,
    weapons_by_id: Dict[str, "Weapon"],
    reward_table: Dict[str, List[Tuple[str, int, int]]],
    material_sources: Counter,
) -> None:
    """Mirror of the dismantle API: break spare stored swords (lowest first) for the max failure reward."""
    # Keep swords an evolution asks for by id (rare_05, rare_06, epic_04 ...), as a player would.
    protected = {
        key.split("_", 1)[1]
        for item in json.loads(EVOLUTION_REQUIREMENTS_PATH.read_text(encoding="utf-8"))
        for key in item["requiredWeapons"]
        if not key.endswith("_or_higher")
    }
    candidates = sorted(
        (wid for wid, count in weapon_inventory.items() if count > 0 and wid != "normal_01" and wid not in protected),
        key=lambda wid: (GRADE_ORDER[weapons_by_id[wid].grade], weapons_by_id[wid].stage),
    )
    for weapon_id in candidates:
        group = reward_table[weapons_by_id[weapon_id].failure_reward_group]
        if not any(mid == material_id and max_amount > 0 for mid, _min, max_amount in group):
            continue
        while materials.get(material_id, 0) < needed:
            spare = weapon_inventory[weapon_id] - (1 if weapon_id == current_weapon_id else 0)
            if spare <= 0:
                break
            weapon_inventory[weapon_id] -= 1
            for mid, _min, max_amount in group:
                if max_amount > 0:
                    materials[mid] += max_amount
                    material_sources[mid] += max_amount
        if materials.get(material_id, 0) >= needed:
            return


ENHANCE_MATERIAL_COSTS = load_enhance_material_costs()


def load_reward_table() -> Dict[str, List[Tuple[str, int, int]]]:
    raw = json.loads(FAILURE_REWARDS_PATH.read_text(encoding="utf-8"))
    reward_table: Dict[str, List[Tuple[str, int, int]]] = {}
    for item in raw:
        reward_table[item["groupId"]] = [
            (reward["materialId"], reward["minAmount"], reward["maxAmount"])
            for reward in item["rewards"]
        ]
    return reward_table


def load_evolution_requirements() -> Dict[str, dict]:
    """Reads the slot-keyed lineage template into the simulator's single-lineage shape.

    The simulator models one lineage, so `{lineage}_x` becomes a slot id. The other lineage's gate
    sword (`{gate}_rare_08`) is NOT modeled and is skipped: it needs a second lineage climbed to
    rare_08, which only a multi-lineage simulation (economy re-tune task) can cost properly.
    The evolving sword itself is added back so the reserve-one-copy logic below is unchanged.
    """
    raw = json.loads(EVOLUTION_REQUIREMENTS_PATH.read_text(encoding="utf-8"))
    requirements = {}
    for item in raw:
        slot_id = item["fromSlotId"]
        required = {slot_id: 1}
        for template_id, amount in item["requiredWeapons"].items():
            if template_id.startswith("{gate}_"):
                continue
            key = template_id.split("_", 1)[1]
            required[key] = required.get(key, 0) + amount
        requirements[slot_id] = {**item, "fromWeaponId": slot_id, "requiredWeapons": required}
    return requirements


def load_weapon_gold_values(path: Path, key: str) -> Dict[str, int]:
    raw = json.loads(path.read_text(encoding="utf-8"))
    return {item["weaponId"]: item[key] for item in raw}


def calculate_invested_gold(
    weapons: List[Weapon],
    weapons_by_id: Dict[str, Weapon],
    enhance_costs: Dict[str, int],
) -> Dict[str, int]:
    invested_by_weapon_id: Dict[str, int] = {}
    cumulative_gold = 0
    for weapon in sorted(weapons, key=lambda item: (grade_order(item.grade), item.stage)):
        invested_by_weapon_id[weapon.id] = cumulative_gold
        next_weapon = weapons_by_id.get(weapon.next_weapon_id or "")
        if next_weapon is not None and next_weapon.grade == weapon.grade:
            cumulative_gold += enhance_costs.get(weapon.id, 0)
    return invested_by_weapon_id


def calculate_sale_prices(
    weapons: List[Weapon],
    weapons_by_id: Dict[str, Weapon],
    configured_sale_prices: Dict[str, int],
    enhance_costs: Dict[str, int],
) -> Dict[str, int]:
    invested_by_weapon_id = calculate_invested_gold(weapons, weapons_by_id, enhance_costs)
    return {
        weapon.id: max(
            configured_sale_prices.get(weapon.id, 0),
            int(invested_by_weapon_id[weapon.id] * MIN_PROFIT_MULTIPLIER),
        )
        for weapon in weapons
    }


def reward_rolls(group_id: str, reward_table: Dict[str, List[Tuple[str, int, int]]]) -> Dict[str, int]:
    rewards: Dict[str, int] = {}
    for material_id, min_amount, max_amount in reward_table[group_id]:
        amount = random.randint(min_amount, max_amount)
        if amount > 0:
            rewards[material_id] = amount
    return rewards


def merge_materials(materials: Counter, rewards: Dict[str, int]) -> Counter:
    merged = Counter(materials)
    merged.update(rewards)
    return merged


def can_afford(materials: Counter, cost: Dict[str, int]) -> bool:
    return all(materials.get(key, 0) >= value for key, value in cost.items())


def spend(materials: Counter, cost: Dict[str, int]) -> Counter:
    updated = Counter(materials)
    for key, value in cost.items():
        updated[key] -= value
        if updated[key] <= 0:
            del updated[key]
    return updated


def find_weapon_by_grade(weapons_by_id: Dict[str, Weapon], grade: str) -> Weapon:
    candidates = [weapon for weapon in weapons_by_id.values() if weapon.grade == grade]
    return min(candidates, key=lambda weapon: weapon.stage)


def can_evolve(
    current_weapon_id: str,
    inventory: Counter,
    materials: Counter,
    evolution_requirements: Dict[str, dict],
    weapons_by_id: Dict[str, Weapon],
) -> bool:
    requirement = evolution_requirements.get(current_weapon_id)
    if requirement is None:
        return False
    return can_pay_evolution_requirement(current_weapon_id, inventory, materials, requirement, weapons_by_id)


def can_pay_evolution_requirement(
    current_weapon_id: str,
    inventory: Counter,
    materials: Counter,
    requirement: dict,
    weapons_by_id: Dict[str, Weapon],
) -> bool:
    if not all(materials.get(key, 0) >= value for key, value in requirement["requiredMaterials"].items()):
        return False

    simulated_inventory = Counter(inventory)
    try:
        consume_weapon_requirement(simulated_inventory, requirement["requiredWeapons"], current_weapon_id, weapons_by_id)
    except ValueError:
        return False
    return True


def consume_weapon_requirement(
    inventory: Counter,
    required_weapons: Dict[str, int],
    current_weapon_id: str,
    weapons_by_id: Dict[str, Weapon],
) -> None:
    """Mirror of EvolutionService.consumeWeaponRequirement.

    One copy of the current weapon is reserved first so material requirements cannot eat it,
    and `<id>_or_higher` requirements take the lowest qualifying stage first.
    (The simulator has no locked weapons, so the server's locked-weapon rule is a no-op here.)
    """
    if inventory.get(current_weapon_id, 0) <= 0:
        raise ValueError(f"current weapon is not in inventory: {current_weapon_id}")
    remove_exact(inventory, current_weapon_id, 1)

    for requirement_id, amount in required_weapons.items():
        if requirement_id.endswith("_or_higher"):
            base_id = requirement_id[: -len("_or_higher")]
            base_weapon = weapons_by_id[base_id]
            candidates = sorted(
                (
                    weapon
                    for weapon in weapons_by_id.values()
                    if weapon.grade == base_weapon.grade and weapon.stage >= base_weapon.stage
                ),
                key=lambda weapon: weapon.stage,
            )
            remaining = amount
            for candidate in candidates:
                owned = inventory.get(candidate.id, 0)
                if owned <= 0:
                    continue
                used = min(owned, remaining)
                remove_exact(inventory, candidate.id, used)
                remaining -= used
                if remaining <= 0:
                    break
            if remaining > 0:
                raise ValueError(f"not enough range weapons for: {requirement_id}")
            continue

        next_amount = amount
        if requirement_id == current_weapon_id:
            next_amount -= 1
            if next_amount < 0:
                raise ValueError("invalid evolution requirement count for current weapon")
        if next_amount > 0:
            remove_exact(inventory, requirement_id, next_amount)


def remove_exact(inventory: Counter, weapon_id: str, amount: int) -> None:
    current = inventory.get(weapon_id, 0)
    if current < amount:
        raise ValueError(f"not enough weapon copies: {weapon_id}")
    remaining = current - amount
    if remaining <= 0:
        del inventory[weapon_id]
    else:
        inventory[weapon_id] = remaining


def evolve_weapon(
    current_weapon_id: str,
    inventory: Counter,
    materials: Counter,
    evolution_requirements: Dict[str, dict],
    weapons_by_id: Dict[str, Weapon],
) -> tuple[str, Counter, Counter]:
    requirement = evolution_requirements[current_weapon_id]
    updated_materials = Counter(materials)
    for material_id, amount in requirement["requiredMaterials"].items():
        updated_materials[material_id] -= amount
        if updated_materials[material_id] <= 0:
            del updated_materials[material_id]

    updated_inventory = Counter(inventory)
    consume_weapon_requirement(updated_inventory, requirement["requiredWeapons"], current_weapon_id, weapons_by_id)
    target_weapon = find_weapon_by_grade(weapons_by_id, requirement["toGrade"])
    updated_inventory[target_weapon.id] += 1
    return target_weapon.id, updated_inventory, updated_materials


class Clock:
    """Idle time spent waiting for gold or materials in one run."""

    def __init__(self) -> None:
        self.seconds = 0


def wait_for_material(material_id: str, amount: int, materials: Counter, attack_power: int, clock: Clock,
                      material_sources: Counter) -> bool:
    """Wait in the region that drops this material until `amount` are owned; gold keeps coming meanwhile."""
    short = amount - materials.get(material_id, 0)
    if short <= 0:
        return True
    region = REGION_MATERIAL.get(material_id)
    if region is None:
        return False
    # idle drops (1 per MATERIAL_SECONDS) plus the 봉인석 chest (CHEST_MATERIALS per STONE_BREAK_SECONDS), same speed
    per_second = material_rate(region, attack_power) * (1 / MATERIAL_SECONDS + CHEST_MATERIALS / STONE_BREAK_SECONDS)
    per_second += INTRUDER_MATERIALS_PER_SECOND   # 침입자: chance x materials per window, whatever the sword
    seconds = math.ceil(short / per_second)
    clock.seconds += seconds
    materials[material_id] += short
    material_sources[material_id] += short
    gold = int(seconds * gold_per_strike(attack_power, region) * gold_scale(CURRENT["slot"]))
    materials["gold"] += gold
    material_sources["gold"] += gold
    return True


def make_and_dismantle_for(material_id: str, amount: int, materials: Counter, unlocked: List[str],
                           purchase_costs: Dict[str, Dict[str, int]], weapons_by_id: Dict[str, Weapon],
                           reward_table: Dict[str, List[Tuple[str, int, int]]], attack_power: int, clock: Clock,
                           material_sources: Counter, material_sinks: Counter) -> int:
    """For materials no region drops (evolution_fixed_stone, black_jade_heart): make the cheapest unlocked sword
    whose dismantle reward includes it, then dismantle it (max failure reward). Returns swords made."""
    made = 0
    while materials.get(material_id, 0) < amount and made < 40:
        options = []
        for weapon_id in unlocked:
            group = reward_table[weapons_by_id[weapon_id].failure_reward_group]
            gives = max((mx for mid, _mn, mx in group if mid == material_id), default=0)
            cost = purchase_costs.get(weapon_id)
            if gives > 0 and cost and all(m in REGION_MATERIAL for m in cost):
                options.append((sum(cost.values()) / gives, weapon_id, cost, group))
        if not options:
            break
        _, weapon_id, cost, group = min(options)
        for mid, need in cost.items():
            wait_for_material(mid, need, materials, attack_power, clock, material_sources)
        spent = spend(materials, cost)
        materials.clear()
        materials.update(spent)
        material_sinks.update(cost)
        for mid, _mn, mx in group:
            if mx > 0:
                materials[mid] += mx
                material_sources[mid] += mx
        made += 1
    return made


def buy_evolution_weapons(
    current_weapon_id: str,
    inventory: Counter,
    materials: Counter,
    requirement: dict,
    unlocked: List[str],
    purchase_costs: Dict[str, Dict[str, int]],
    weapons_by_id: Dict[str, Weapon],
    material_sinks: Counter,
    clock: "Clock" = None,
    attack_power: int = 0,
    material_sources: Counter = None,
) -> int:
    """At the grade cap, make the missing evolution swords at the exchange (since 2026-12-08 an enhancement
    leaves no previous stage, so the exchange is where material swords come from). Only swords made before
    (unlocked) can be made. Returns how many were made."""
    bought = 0
    for requirement_id, amount in requirement["requiredWeapons"].items():
        base_id = requirement_id[: -len("_or_higher")] if requirement_id.endswith("_or_higher") else requirement_id
        if base_id not in unlocked:
            continue
        while True:
            trial = Counter(inventory)
            try:
                consume_weapon_requirement(trial, {requirement_id: amount}, current_weapon_id, weapons_by_id)
                break
            except ValueError:
                pass
            cost = purchase_costs.get(base_id, {})
            if not can_afford(materials, cost):
                if clock is None or not all(wait_for_material(m, n, materials, attack_power, clock, material_sources)
                                            for m, n in cost.items()):
                    break
            spent = spend(materials, cost)
            materials.clear()
            materials.update(spent)
            material_sinks.update(cost)
            inventory[base_id] += 1
            bought += 1
    return bought


def pick_affordable_weapon(
    unlocked: List[str],
    weapons_by_id: Dict[str, Weapon],
    materials: Counter,
    purchase_costs: Dict[str, Dict[str, int]],
    require_progressable: bool = False,
) -> str:
    unlocked_weapons = sorted(
        (
            weapons_by_id[weapon_id]
            for weapon_id in unlocked
            if not require_progressable or weapons_by_id[weapon_id].next_weapon_id is not None
        ),
        key=lambda weapon: (grade_order(weapon.grade), weapon.stage),
    )
    for weapon in reversed(unlocked_weapons):
        if can_afford(materials, purchase_costs.get(weapon.id, {})):
            return weapon.id
    return unlocked_weapons[0].id if unlocked_weapons else "normal_01"


def grade_order(grade: str) -> int:
    return {"normal": 0, "rare": 1, "epic": 2, "legendary": 3}.get(grade, 99)


def choose_best_owned_weapon(inventory: Counter, weapons_by_id: Dict[str, Weapon]) -> str:
    owned = [
        weapons_by_id[weapon_id]
        for weapon_id, amount in inventory.items()
        if amount > 0 and weapon_id in weapons_by_id
    ]
    if not owned:
        return "normal_01"
    return max(owned, key=lambda weapon: (grade_order(weapon.grade), weapon.stage)).id


def choose_best_owned_progressable_weapon(inventory: Counter, weapons_by_id: Dict[str, Weapon]) -> str | None:
    owned = [
        weapons_by_id[weapon_id]
        for weapon_id, amount in inventory.items()
        if amount > 0 and weapon_id in weapons_by_id and weapons_by_id[weapon_id].next_weapon_id is not None
    ]
    if not owned:
        return None
    return max(owned, key=lambda weapon: (grade_order(weapon.grade), weapon.stage)).id


def ensure_grade_floor(
    inventory: Counter,
    unlocked: List[str],
    destroyed_grade: str,
    weapons_by_id: Dict[str, Weapon],
) -> Counter:
    if destroyed_grade == "normal":
        return inventory
    has_grade_weapon = any(
        amount > 0 and weapons_by_id[weapon_id].grade == destroyed_grade
        for weapon_id, amount in inventory.items()
        if weapon_id in weapons_by_id
    )
    if has_grade_weapon:
        return inventory
    floor_weapon = find_weapon_by_grade(weapons_by_id, destroyed_grade)
    if floor_weapon.id not in unlocked:
        return inventory
    inventory[floor_weapon.id] += 1
    return inventory


def simulate_once(
    start_weapon_id: str,
    target_weapon_id: str,
    weapons_by_id: Dict[str, Weapon],
    enhance_table: Dict[str, Tuple[float, float]],
    reward_table: Dict[str, List[Tuple[str, int, int]]],
    evolution_requirements: Dict[str, dict],
    purchase_costs: Dict[str, Dict[str, int]],
    sale_prices: Dict[str, int],
    enhance_costs: Dict[str, int],
    max_attempts: int,
    region: int,
) -> dict:
    current_weapon_id = start_weapon_id
    unlocked = [start_weapon_id]
    weapon_inventory = Counter({start_weapon_id: 1})
    # A new save starts with the server's starting gold; later segments start from 0 and live on idle gold.
    initial_gold = DEFAULT_STARTING_GOLD if start_weapon_id == "normal_01" else 0
    materials = Counter({"gold": initial_gold})
    clock = Clock()
    exchanges = 0
    pity_stacks = Counter()
    material_sources = Counter()
    material_sources["gold"] += initial_gold
    material_sinks = Counter()
    attempts = 0
    destructions = 0
    repurchases = 0
    evolutions = 0
    cap_resets = 0
    day = 0
    next_day_at = 0

    while current_weapon_id != target_weapon_id and attempts < max_attempts:
        CURRENT["slot"] = current_weapon_id
        while DAILY["on"] and clock.seconds >= next_day_at:
            package = daily_package(day, weapons_by_id[current_weapon_id], enhance_costs, weapons_by_id)
            materials = merge_materials(materials, package)
            material_sources.update(package)
            material_sources["daily_gold"] += package["gold"]
            day += 1
            next_day_at += 86400
        if can_evolve(current_weapon_id, weapon_inventory, materials, evolution_requirements, weapons_by_id):
            requirement = evolution_requirements[current_weapon_id]
            current_weapon_id, weapon_inventory, materials = evolve_weapon(
                current_weapon_id,
                weapon_inventory,
                materials,
                evolution_requirements,
                weapons_by_id,
            )
            material_sinks.update(requirement["requiredMaterials"])
            pity_stacks[weapons_by_id[requirement["fromWeaponId"]].grade] = 0
            if current_weapon_id not in unlocked:
                unlocked.append(current_weapon_id)
            evolutions += 1
            continue

        weapon = weapons_by_id[current_weapon_id]
        if weapon.next_weapon_id is None and current_weapon_id in evolution_requirements:
            requirement = evolution_requirements[current_weapon_id]
            made = buy_evolution_weapons(current_weapon_id, weapon_inventory, materials, requirement, unlocked,
                                         purchase_costs, weapons_by_id, material_sinks, clock, weapon.attack_power,
                                         material_sources)
            exchanges += made
            for material_id, need in requirement["requiredMaterials"].items():
                if not wait_for_material(material_id, need, materials, weapon.attack_power, clock, material_sources):
                    exchanges += make_and_dismantle_for(material_id, need, materials, unlocked, purchase_costs,
                                                        weapons_by_id, reward_table, weapon.attack_power, clock,
                                                        material_sources, material_sinks)
            if can_evolve(current_weapon_id, weapon_inventory, materials, evolution_requirements, weapons_by_id):
                continue
        if weapon.next_weapon_id is None:
            owned_progressable_weapon_id = choose_best_owned_progressable_weapon(weapon_inventory, weapons_by_id)
            if owned_progressable_weapon_id is not None:
                current_weapon_id = owned_progressable_weapon_id
                cap_resets += 1
                continue

            purchase_weapon_id = pick_affordable_weapon(
                unlocked,
                weapons_by_id,
                materials,
                purchase_costs,
                require_progressable=True,
            )
            purchase_cost = purchase_costs[purchase_weapon_id]
            if can_afford(materials, purchase_cost):
                materials = spend(materials, purchase_cost)
                material_sinks.update(purchase_cost)
                weapon_inventory[purchase_weapon_id] += 1
                current_weapon_id = purchase_weapon_id
                repurchases += 1
            else:
                current_weapon_id = "normal_01"
                weapon_inventory["normal_01"] += 1
            cap_resets += 1
            continue

        success_rate, _fail_rate = enhance_table[current_weapon_id]
        gold_cost = enhance_costs[current_weapon_id]
        shortfall = gold_cost - materials.get("gold", 0)
        if shortfall > 0:
            # Wait on the seal stone: the equipped sword earns attack x region bonus per second (server time).
            per_second = gold_per_strike(weapon.attack_power, region) * STRIKES_PER_SECOND * gold_scale(weapon.id)
            if per_second <= 0:
                break
            seconds = math.ceil(shortfall / per_second)
            if DAILY["on"] and clock.seconds + seconds > next_day_at:
                # wait until the next day's package only, then look again
                seconds = next_day_at - clock.seconds
                clock.seconds += seconds
                earned = int(seconds * per_second)
                materials["gold"] += earned
                material_sources["gold"] += earned
                continue
            clock.seconds += seconds
            earned = math.ceil(seconds * per_second)
            materials["gold"] += earned
            material_sources["gold"] += earned
        material_cost = ENHANCE_MATERIAL_COSTS.get(current_weapon_id, {})
        for material_id, amount in material_cost.items():
            if materials.get(material_id, 0) < amount:
                dismantle_for_material(material_id, amount, current_weapon_id, weapon_inventory, materials,
                                       weapons_by_id, reward_table, material_sources)
        for material_id, amount in material_cost.items():
            wait_for_material(material_id, amount, materials, weapon.attack_power, clock, material_sources)
        if not can_afford(materials, material_cost):
            break

        materials = spend(materials, {"gold": gold_cost, **material_cost})
        material_sinks.update({"gold": gold_cost, **material_cost})
        pity_bonus = min(0.20, pity_stacks[weapon.grade] * 0.02)
        # 흑옥로 Lv 1 (facilities.json: 0.2%p per level; the simulator does not buy upgrades)
        success_threshold = min(1.0, success_rate + pity_bonus + FORGE_BONUS)
        attempts += 1
        roll = random.random()
        if roll < success_threshold:
            next_weapon_id = weapon.next_weapon_id
            if next_weapon_id is None:
                break
            # the sword itself advances; no previous stage is left (2026-12-08). The starter (normal_01) stays.
            if current_weapon_id != "normal_01":
                remove_exact(weapon_inventory, current_weapon_id, 1)
            weapon_inventory[next_weapon_id] += 1
            current_weapon_id = next_weapon_id
            if next_weapon_id not in unlocked:
                unlocked.append(next_weapon_id)
            continue

        destructions += 1
        remove_exact(weapon_inventory, current_weapon_id, 1)
        rewards = reward_rolls(weapon.failure_reward_group, reward_table)
        materials = merge_materials(materials, rewards)
        material_sources.update(rewards)
        pity_stacks[weapon.grade] += 1
        weapon_inventory["normal_01"] += 1
        weapon_inventory = ensure_grade_floor(weapon_inventory, unlocked, weapon.grade, weapons_by_id)
        current_weapon_id = choose_best_owned_weapon(weapon_inventory, weapons_by_id)

        if unlocked:
            purchase_weapon_id = pick_affordable_weapon(
                unlocked,
                weapons_by_id,
                materials,
                purchase_costs,
                require_progressable=True,
            )
            purchase_cost = purchase_costs[purchase_weapon_id]
            if can_afford(materials, purchase_cost):
                materials = spend(materials, purchase_cost)
                material_sinks.update(purchase_cost)
                weapon_inventory[purchase_weapon_id] += 1
                current_weapon_id = purchase_weapon_id
                repurchases += 1

    return {
        "start_weapon_id": start_weapon_id,
        "target_weapon_id": target_weapon_id,
        "attempts": attempts,
        "destructions": destructions,
        "repurchases": repurchases,
        "evolutions": evolutions,
        "cap_resets": cap_resets,
        "reached": current_weapon_id == target_weapon_id,
        "initial_gold": initial_gold,
        "idle_seconds": clock.seconds,
        "exchanges": exchanges,
        "region": region,
        "material_sources": dict(material_sources),
        "material_sinks": dict(material_sinks),
        "remaining_materials": dict(materials),
    }


def percentile(values: List[int], ratio: float) -> int:
    if not values:
        return 0
    sorted_values = sorted(values)
    index = int(ratio * (len(sorted_values) - 1))
    return sorted_values[index]


def summarize(rows: List[dict]) -> str:
    attempts = [row["attempts"] for row in rows]
    destructions = [row["destructions"] for row in rows]
    repurchases = [row["repurchases"] for row in rows]
    evolutions = [row["evolutions"] for row in rows]
    cap_resets = [row["cap_resets"] for row in rows]
    reached_count = sum(1 for row in rows if row["reached"])
    material_sources = Counter()
    material_sinks = Counter()
    for row in rows:
        material_sources.update(row["material_sources"])
        material_sinks.update(row["material_sinks"])

    if len(attempts) >= 10:
        p10 = statistics.quantiles(attempts, n=10)[0]
        p90 = statistics.quantiles(attempts, n=10)[-1]
    else:
        p10 = min(attempts)
        p90 = max(attempts)

    lines = [
        "# Balance Summary",
        "",
        f"- simulations: {len(rows)}",
        f"- reached rate: {reached_count / len(rows):.2%}",
        f"- mean attempts: {statistics.mean(attempts):.2f}",
        f"- median attempts: {statistics.median(attempts):.2f}",
        f"- mean destructions: {statistics.mean(destructions):.2f}",
        f"- mean repurchases: {statistics.mean(repurchases):.2f}",
        f"- mean evolutions: {statistics.mean(evolutions):.2f}",
        f"- mean cap resets: {statistics.mean(cap_resets):.2f}",
        f"- p10 attempts: {p10:.2f}",
        f"- p90 attempts: {p90:.2f}",
        f"- p95 attempts: {percentile(attempts, 0.95):.2f}",
        "",
        "## Material Sources",
        "",
        *[f"- {material_id}: {amount}" for material_id, amount in sorted(material_sources.items())],
        "",
        "## Material Sinks",
        "",
        *[f"- {material_id}: {amount}" for material_id, amount in sorted(material_sinks.items())],
        "",
    ]

    lines.extend(segment_summary(rows))

    if statistics.mean(attempts) > 500:
        lines.append("- warning: progression is very slow")
    if reached_count / len(rows) < 0.5:
        lines.append("- warning: many runs fail to reach the target")

    return "\n".join(lines)


def segment_summary(rows: List[dict]) -> List[str]:
    grouped: Dict[Tuple[str, str], List[dict]] = {}
    for row in rows:
        key = (row["start_weapon_id"], row["target_weapon_id"])
        grouped.setdefault(key, []).append(row)

    lines = ["## Segments", ""]
    for key, segment_rows in grouped.items():
        segment_attempts = [row["attempts"] for row in segment_rows]
        reached_count = sum(1 for row in segment_rows if row["reached"])
        destructions = [row["destructions"] for row in segment_rows]
        repurchases = [row["repurchases"] for row in segment_rows]
        cap_resets = [row["cap_resets"] for row in segment_rows]
        exchanges = [row["exchanges"] for row in segment_rows]
        idle_hours = [row["idle_seconds"] / 3600 for row in segment_rows]
        lines.extend([
            f"### {key[0]} -> {key[1]}",
            "",
            f"- simulations: {len(segment_rows)}",
            f"- reached rate: {reached_count / len(segment_rows):.2%}",
            f"- mean attempts: {statistics.mean(segment_attempts):.2f}",
            f"- p90 attempts: {percentile(segment_attempts, 0.90):.2f}",
            f"- p95 attempts: {percentile(segment_attempts, 0.95):.2f}",
            f"- max attempts: {max(segment_attempts)}",
            f"- mean destructions: {statistics.mean(destructions):.2f}",
            f"- mean repurchases: {statistics.mean(repurchases):.2f}",
            f"- mean cap resets: {statistics.mean(cap_resets):.2f}",
            f"- mean exchange swords: {statistics.mean(exchanges):.2f}",
            f"- mean idle hours (gold wait, region {segment_rows[0]['region']}): {statistics.mean(idle_hours):.2f}",
            f"- p90 idle hours: {percentile(idle_hours, 0.90):.2f}",
            "",
        ])
    return lines


def main() -> None:
    global MATERIAL_SECONDS
    parser = argparse.ArgumentParser(description="Sword Forge balance simulator")
    parser.add_argument("--runs", type=int, default=10000)
    parser.add_argument("--max-attempts", type=int, default=5000)
    parser.add_argument("--material-seconds", type=int, default=30,
                        help="idle seconds per region material")
    parser.add_argument("--region", type=int, default=1, help="seal stone region for idle gold (bonus +10%% per region from 2)")
    parser.add_argument("--no-daily", action="store_true", help="idle only: no minigames, missions, attendance or raids")
    parser.add_argument("--minigame-grade", default="B", help="assumed minigame grade (S, A, B, C)")
    for anchor in ("rare_01", "epic_01", "legendary_01", "legendary_04"):
        parser.add_argument(f"--anchor-{anchor}", type=float, default=None, help=f"override economy.json gold scale at {anchor}")
    args = parser.parse_args()
    MATERIAL_SECONDS = args.material_seconds
    global UNDERPOWERED_FLOOR, WEAKNESS_MATERIAL_BONUS
    grounds = json.loads((ROOT / "src/main/resources/data/hunting_grounds.json").read_text(encoding="utf-8"))
    raids = json.loads((ROOT / "src/main/resources/data/raids.json").read_text(encoding="utf-8"))
    global STONE_BREAK_SECONDS, CHEST_MATERIALS
    global INTRUDER_MATERIALS_PER_SECOND
    INTRUDER_MATERIALS_PER_SECOND = grounds["intruder"]["chance"] * grounds["intruder"]["materials"] / grounds["intruder"]["windowSeconds"]
    STONE_BREAK_SECONDS = grounds["stoneBreakSeconds"]
    CHEST_MATERIALS = next(iter(grounds["grounds"][0]["chest"]["materials"].values()))
    UNDERPOWERED_FLOOR = grounds["underpoweredFloor"]
    minigames = json.loads((ROOT / "src/main/resources/data/minigames.json").read_text(encoding="utf-8"))
    missions = json.loads((ROOT / "src/main/resources/data/missions.json").read_text(encoding="utf-8"))
    plays = minigames["dailyRewards"]
    mg_gold = 0.0
    mg_material = 0
    for game in minigames["games"]:
        for reward in game["rewards"].get(args.minigame_grade, []):
            share = reward.get("chance", 1.0) * plays
            if reward["type"] == "gold_x_enhance_cost":
                mg_gold += reward["amount"] * share
            elif reward["type"] == "material_region":
                mg_material += int(reward["amount"] * share)
    DAILY.update({
        "on": not args.no_daily,
        "minigame_gold": mg_gold,
        "minigame_material": mg_material,
        "mission_daily": sum(m["reward"]["goldCostMultiplier"] for m in missions["daily"]) + missions["dailyAll"]["goldCostMultiplier"],
        "mission_weekly": sum(m["reward"]["goldCostMultiplier"] for m in missions["weekly"]) + missions["weeklyAll"]["goldCostMultiplier"],
        "attendance": [a["goldCostMultiplier"] for a in missions["attendance"]],
        "raid_entries": raids["dailyEntries"],
        "chest_gold": raids["bosses"][0]["chest"]["goldCostMultiplier"],
        "chest_material": next(iter(raids["bosses"][0]["chest"]["materials"].values())),
    })
    WEAKNESS_MATERIAL_BONUS = grounds["weaknessMaterialBonus"]

    weapons = load_weapons()
    enhance_table = load_enhance_table()
    reward_table = load_reward_table()
    evolution_requirements = load_evolution_requirements()
    purchase_costs = json.loads(PURCHASE_COSTS_PATH.read_text(encoding="utf-8"))
    purchase_costs_by_id = {entry["weaponId"]: entry["cost"] for entry in purchase_costs}
    configured_sale_prices = load_weapon_gold_values(WEAPON_SALE_PRICES_PATH, "goldPrice")
    enhance_costs = load_weapon_gold_values(ENHANCE_COSTS_PATH, "goldCost")
    weapons_by_id = {weapon.id: weapon for weapon in weapons}
    ref_by_region = {b["region"]: b["refSlot"] for b in raids["bosses"]}
    for g in grounds["grounds"]:
        REGION_GROUNDS[g["region"]] = (weapons_by_id[ref_by_region[g["region"]]].attack_power, g["weakness"])
        REGION_MATERIAL_BY_REGION[g["region"]] = g["materialId"]
    anchors = json.loads((ROOT / "src/main/resources/data/economy.json").read_text(encoding="utf-8"))["secondsPerEnhanceAnchors"]
    for key, value in list(vars(args).items()):
        if key.startswith("anchor_") and value is not None:
            anchors[key[len("anchor_"):]] = value
    anchors = {k: v for k, v in anchors.items() if v > 0}
    slot_order = [w.id for w in weapons]
    seconds = interpolate_scales(slot_order, anchors)
    first = min(slot_order.index(s) for s in anchors)
    for i, slot in enumerate(slot_order):
        attack = weapons_by_id[slot].attack_power
        cost = enhance_costs.get(slot, 0)
        # before the first anchor the plan/08 pace stays (scale 1); after: cost / (attack x target seconds), max 1
        GOLD_SCALE[slot] = 1.0 if i < first or cost <= 0 else min(1.0, cost / (attack * seconds[slot]))
    DAILY["raid_slots"] = dict(ref_by_region)
    DAILY["raid_refs"] = {r: (weapons_by_id[slot].attack_power, enhance_costs.get(slot, 0)) for r, slot in ref_by_region.items()}
    sale_prices = calculate_sale_prices(weapons, weapons_by_id, configured_sale_prices, enhance_costs)

    targets = [
        ("normal_01", "epic_02"),
        ("normal_01", "rare_01"),
        ("rare_01", "epic_01"),
        ("epic_01", "legendary_01"),
        ("legendary_01", "legendary_04"),
    ]

    OUTPUT_CSV.parent.mkdir(parents=True, exist_ok=True)
    rows: List[dict] = []

    for start_weapon_id, target_weapon_id in targets:
        for _ in range(args.runs):
            rows.append(
                simulate_once(
                    start_weapon_id=start_weapon_id,
                    target_weapon_id=target_weapon_id,
                    weapons_by_id=weapons_by_id,
                    enhance_table=enhance_table,
                    reward_table=reward_table,
                    evolution_requirements=evolution_requirements,
                    purchase_costs=purchase_costs_by_id,
                    sale_prices=sale_prices,
                    enhance_costs=enhance_costs,
                    max_attempts=args.max_attempts,
                    region=args.region,
                )
            )

    with OUTPUT_CSV.open("w", newline="", encoding="utf-8") as fp:
        writer = csv.DictWriter(
            fp,
                fieldnames=[
                    "start_weapon_id",
                    "target_weapon_id",
                    "attempts",
                    "destructions",
                    "repurchases",
                    "evolutions",
                    "cap_resets",
                    "reached",
                    "initial_gold",
                    "idle_seconds",
                    "exchanges",
                    "region",
                    "material_sources",
                    "material_sinks",
                    "remaining_materials",
                ],
            )
        writer.writeheader()
        for row in rows:
            writer.writerow({
                **row,
                "material_sources": json.dumps(row["material_sources"], ensure_ascii=False),
                "material_sinks": json.dumps(row["material_sinks"], ensure_ascii=False),
                "remaining_materials": json.dumps(row["remaining_materials"], ensure_ascii=False),
            })

    OUTPUT_MD.write_text(summarize(rows), encoding="utf-8")
    print(f"wrote {OUTPUT_CSV}")
    print(f"wrote {OUTPUT_MD}")


if __name__ == "__main__":
    main()
