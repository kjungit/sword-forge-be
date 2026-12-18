#!/usr/bin/env python3
from __future__ import annotations

import argparse
import json
from datetime import datetime
from pathlib import Path
from typing import Any


ROOT = Path(__file__).resolve().parents[1]
DATA_DIR = ROOT / "src/main/resources/data"
SCHEMA_DIR = ROOT / "schemas"

SCHEMAS = {
    "weapons.json": "weapon.schema.json",
    "enhance_table.json": "enhance.schema.json",
    "failure_rewards.json": "failure_reward.schema.json",
    "weapon_purchase_costs.json": "weapon_purchase.schema.json",
    "weapon_sale_prices.json": "weapon_sale.schema.json",
    "enhance_costs.json": "enhance_cost.schema.json",
    "evolution_requirements.json": "evolution_requirement.schema.json",
    "special_items.json": "special_item.schema.json",
    "item_purchase_prices.json": "item_purchase.schema.json",
    "materials.json": "material.schema.json",
    "sword_options.json": "sword_options.schema.json",
    "forms.json": "forms.schema.json",
    "codex.json": "codex.schema.json",
    "raids.json": "raids.schema.json",
    "hunting_grounds.json": "hunting_grounds.schema.json",
    "facilities.json": "facilities.schema.json",
    "missions.json": "missions.schema.json",
    "economy.json": "economy.schema.json",
}

KNOWN_MATERIAL_IDS = {
    "cracked_iron_piece",
    "cold_ember_powder",
    "blue_black_jade_fragment",
    "grudge_iron_dust",
    "cracked_soul_stone",
    "abyss_trace",
    "sealed_stardust",
    "cataclysm_remnant",
    "evolution_fixed_stone",
    "black_jade_heart",
    "gold",
}

GRADE_ORDER = {"normal": 0, "rare": 1, "epic": 2, "legendary": 3}
MIN_SELL_PROFIT_MULTIPLIER = 2


def load_json(path: Path) -> Any:
    return json.loads(path.read_text(encoding="utf-8"))


def validate_schema(schema: dict[str, Any], value: Any, label: str, path: str = "$") -> list[str]:
    errors: list[str] = []

    schema_type = schema.get("type")
    if schema_type == "object":
        if not isinstance(value, dict):
            return [f"{label}{path}: expected object"]
        properties = schema.get("properties", {})
        required = schema.get("required", [])
        for key in required:
            if key not in value:
                errors.append(f"{label}{path}: missing required property '{key}'")
        if schema.get("additionalProperties", True) is False:
            allowed_keys = set(properties.keys())
            extra_keys = set(value.keys()) - allowed_keys
            if extra_keys:
                errors.append(f"{label}{path}: additional properties not allowed: {sorted(extra_keys)}")
        for key, child_schema in properties.items():
            if key in value:
                errors.extend(validate_schema(child_schema, value[key], label, f"{path}.{key}"))
        additional_properties = schema.get("additionalProperties", True)
        if isinstance(additional_properties, dict):
            known_keys = set(properties.keys())
            for key, child_value in value.items():
                if key not in known_keys:
                    errors.extend(validate_schema(additional_properties, child_value, label, f"{path}.{key}"))
        return errors

    if schema_type == "array":
        if not isinstance(value, list):
            return [f"{label}{path}: expected array"]
        item_schema = schema.get("items")
        if item_schema is not None:
            for index, item in enumerate(value):
                errors.extend(validate_schema(item_schema, item, label, f"{path}[{index}]"))
        return errors

    if schema_type == "string":
        if not isinstance(value, str):
            return [f"{label}{path}: expected string"]
        if "minLength" in schema and len(value) < schema["minLength"]:
            errors.append(f"{label}{path}: string shorter than minLength {schema['minLength']}")
        if "enum" in schema and value not in schema["enum"]:
            errors.append(f"{label}{path}: value '{value}' not in enum {schema['enum']}")
        if schema.get("format") == "date-time":
            if not is_datetime(value):
                errors.append(f"{label}{path}: invalid date-time format")
        return errors

    if schema_type == "integer":
        if not is_integer(value):
            return [f"{label}{path}: expected integer"]
        if "minimum" in schema and value < schema["minimum"]:
            errors.append(f"{label}{path}: value {value} < minimum {schema['minimum']}")
        if "maximum" in schema and value > schema["maximum"]:
            errors.append(f"{label}{path}: value {value} > maximum {schema['maximum']}")
        return errors

    if schema_type == "number":
        if not is_number(value):
            return [f"{label}{path}: expected number"]
        if "minimum" in schema and value < schema["minimum"]:
            errors.append(f"{label}{path}: value {value} < minimum {schema['minimum']}")
        if "maximum" in schema and value > schema["maximum"]:
            errors.append(f"{label}{path}: value {value} > maximum {schema['maximum']}")
        return errors

    if schema_type == "boolean":
        if not isinstance(value, bool):
            return [f"{label}{path}: expected boolean"]
        return errors

    return errors


def is_integer(value: Any) -> bool:
    return isinstance(value, int) and not isinstance(value, bool)


def is_number(value: Any) -> bool:
    return (isinstance(value, int) or isinstance(value, float)) and not isinstance(value, bool)


def is_datetime(value: str) -> bool:
    normalized = value[:-1] + "+00:00" if value.endswith("Z") else value
    try:
        datetime.fromisoformat(normalized)
        return True
    except ValueError:
        return False


def calculate_invested_gold(
    weapons: list[dict[str, Any]],
    weapons_by_id: dict[str, dict[str, Any]],
    enhance_cost_by_weapon_id: dict[str, int],
) -> dict[str, int]:
    invested_by_weapon_id: dict[str, int] = {}
    cumulative_gold = 0
    for weapon in sorted(weapons, key=lambda item: (GRADE_ORDER[item["grade"]], item["stage"])):
        invested_by_weapon_id[weapon["id"]] = cumulative_gold
        next_weapon_id = weapon.get("nextWeaponId")
        next_weapon = weapons_by_id.get(next_weapon_id) if next_weapon_id is not None else None
        if next_weapon is not None and next_weapon["grade"] == weapon["grade"]:
            cumulative_gold += enhance_cost_by_weapon_id.get(weapon["id"], 0)
    return invested_by_weapon_id


def validate_schema_file(schema_filename: str, data_filename: str) -> list[str]:
    schema = load_json(SCHEMA_DIR / schema_filename)
    data = load_json(DATA_DIR / data_filename)
    if isinstance(data, list):
        errors: list[str] = []
        for index, item in enumerate(data):
            errors.extend(validate_schema(schema, item, data_filename, f"$[{index}]"))
        return errors
    return validate_schema(schema, data, data_filename)


def cross_validate() -> list[str]:
    errors: list[str] = []
    weapons = load_json(DATA_DIR / "weapons.json")
    weapon_ids = [item["id"] for item in weapons]
    weapon_id_set = set(weapon_ids)
    weapons_by_id = {item["id"]: item for item in weapons}

    if len(weapon_ids) != len(weapon_id_set):
        errors.append("weapons.json: duplicate weapon ids detected")

    for weapon in weapons:
        next_weapon_id = weapon.get("nextWeaponId")
        if next_weapon_id is not None and next_weapon_id not in weapon_id_set:
            errors.append(f"weapons.json: unknown nextWeaponId {next_weapon_id} for {weapon['id']}")
            continue
        if next_weapon_id is not None:
            next_weapon = weapons_by_id[next_weapon_id]
            if next_weapon["grade"] != weapon["grade"]:
                errors.append(
                    f"weapons.json: grade-crossing nextWeaponId is not allowed: {weapon['id']} -> {next_weapon_id}"
                )
            if next_weapon["stage"] != weapon["stage"] + 1:
                errors.append(
                    f"weapons.json: nextWeaponId must advance exactly one stage: {weapon['id']} -> {next_weapon_id}"
                )

    enhance_table = load_json(DATA_DIR / "enhance_table.json")
    enhance_ids = set()
    for row in enhance_table:
        weapon_id = row["weaponId"]
        if weapon_id not in weapon_id_set:
            errors.append(f"enhance_table.json: unknown weaponId {weapon_id}")
        if weapon_id in enhance_ids:
            errors.append(f"enhance_table.json: duplicate weaponId {weapon_id}")
        enhance_ids.add(weapon_id)
        if round(row["successRate"] + row["failRate"], 10) != 1.0:
            errors.append(f"enhance_table.json: successRate + failRate must equal 1.0 for {weapon_id}")

    purchase_costs = load_json(DATA_DIR / "weapon_purchase_costs.json")
    purchase_weapon_ids = set()
    for row in purchase_costs:
        weapon_id = row["weaponId"]
        if weapon_id not in weapon_id_set:
            errors.append(f"weapon_purchase_costs.json: unknown weaponId {weapon_id}")
        if weapon_id in purchase_weapon_ids:
            errors.append(f"weapon_purchase_costs.json: duplicate weaponId {weapon_id}")
        purchase_weapon_ids.add(weapon_id)
        for material_id in row["cost"]:
            if material_id not in KNOWN_MATERIAL_IDS:
                errors.append(f"weapon_purchase_costs.json: unknown materialId {material_id} for {weapon_id}")
    if purchase_weapon_ids != weapon_id_set:
        missing = sorted(weapon_id_set - purchase_weapon_ids)
        extra = sorted(purchase_weapon_ids - weapon_id_set)
        if missing:
            errors.append(f"weapon_purchase_costs.json: missing weapon ids {missing}")
        if extra:
            errors.append(f"weapon_purchase_costs.json: extra weapon ids {extra}")

    sale_prices = load_json(DATA_DIR / "weapon_sale_prices.json")
    sale_weapon_ids = set()
    for row in sale_prices:
        weapon_id = row["weaponId"]
        if weapon_id not in weapon_id_set:
            errors.append(f"weapon_sale_prices.json: unknown weaponId {weapon_id}")
        if weapon_id in sale_weapon_ids:
            errors.append(f"weapon_sale_prices.json: duplicate weaponId {weapon_id}")
        sale_weapon_ids.add(weapon_id)
    if sale_weapon_ids != weapon_id_set:
        missing = sorted(weapon_id_set - sale_weapon_ids)
        extra = sorted(sale_weapon_ids - weapon_id_set)
        if missing:
            errors.append(f"weapon_sale_prices.json: missing weapon ids {missing}")
        if extra:
            errors.append(f"weapon_sale_prices.json: extra weapon ids {extra}")

    enhance_costs = load_json(DATA_DIR / "enhance_costs.json")
    enhance_cost_weapon_ids = set()
    enhance_cost_by_weapon_id = {}
    for row in enhance_costs:
        weapon_id = row["weaponId"]
        if weapon_id not in weapon_id_set:
            errors.append(f"enhance_costs.json: unknown weaponId {weapon_id}")
        if weapon_id in enhance_cost_weapon_ids:
            errors.append(f"enhance_costs.json: duplicate weaponId {weapon_id}")
        enhance_cost_weapon_ids.add(weapon_id)
        enhance_cost_by_weapon_id[weapon_id] = row["goldCost"]
    if enhance_cost_weapon_ids != weapon_id_set:
        missing = sorted(weapon_id_set - enhance_cost_weapon_ids)
        extra = sorted(enhance_cost_weapon_ids - weapon_id_set)
        if missing:
            errors.append(f"enhance_costs.json: missing weapon ids {missing}")
        if extra:
            errors.append(f"enhance_costs.json: extra weapon ids {extra}")

    invested_gold_by_weapon_id = calculate_invested_gold(weapons, weapons_by_id, enhance_cost_by_weapon_id)
    for row in sale_prices:
        weapon_id = row["weaponId"]
        invested_gold = invested_gold_by_weapon_id.get(weapon_id, 0)
        minimum_sale_gold = invested_gold * MIN_SELL_PROFIT_MULTIPLIER
        if row["goldPrice"] < minimum_sale_gold:
            errors.append(
                "weapon_sale_prices.json: "
                f"{weapon_id} goldPrice {row['goldPrice']} must be >= investedGold {invested_gold} * "
                f"{MIN_SELL_PROFIT_MULTIPLIER}"
            )

    errors.extend(validate_growth_curve(weapons_by_id, enhance_cost_by_weapon_id, sale_prices))

    failure_rewards = load_json(DATA_DIR / "failure_rewards.json")
    reward_group_ids = [row["groupId"] for row in failure_rewards]
    if len(reward_group_ids) != len(set(reward_group_ids)):
        errors.append("failure_rewards.json: duplicate group ids detected")
    reward_group_id_set = set(reward_group_ids)
    reward_materials_by_group = {}
    for row in failure_rewards:
        reward_materials_by_group[row["groupId"]] = {
            reward["materialId"]
            for reward in row["rewards"]
            if reward["maxAmount"] > 0
        }
        for reward in row["rewards"]:
            material_id = reward["materialId"]
            if material_id not in KNOWN_MATERIAL_IDS:
                errors.append(f"failure_rewards.json: unknown materialId {material_id} in {row['groupId']}")
            if reward["minAmount"] > reward["maxAmount"]:
                errors.append(f"failure_rewards.json: minAmount > maxAmount in {row['groupId']}:{material_id}")

    for weapon in weapons:
        if weapon["failureRewardGroup"] not in reward_group_id_set:
            errors.append(f"weapons.json: unknown failureRewardGroup {weapon['failureRewardGroup']} for {weapon['id']}")

    accessible_reward_materials_by_grade = {}
    for weapon in weapons:
        if weapon.get("nextWeaponId") is None:
            continue
        accessible_reward_materials_by_grade.setdefault(weapon["grade"], set()).update(
            reward_materials_by_group.get(weapon["failureRewardGroup"], set())
        )

    evolution_requirements = load_json(DATA_DIR / "evolution_requirements.json")
    max_stage_by_grade = {}
    for weapon in weapons:
        max_stage_by_grade[weapon["grade"]] = max(max_stage_by_grade.get(weapon["grade"], 0), weapon["stage"])
    for row in evolution_requirements:
        # Slot-keyed template: {lineage}/{gate} are filled in by EvolutionRequirementService.
        from_weapon_id = row["fromSlotId"]
        if from_weapon_id not in weapon_id_set:
            errors.append(f"evolution_requirements.json: unknown fromSlotId {from_weapon_id}")
            continue
        source_weapon = weapons_by_id[from_weapon_id]
        if source_weapon["stage"] != max_stage_by_grade[source_weapon["grade"]]:
            errors.append(f"evolution_requirements.json: fromWeaponId must be the max stage for its grade: {from_weapon_id}")
        to_grade = row["toGrade"]
        if to_grade not in {"rare", "epic", "legendary"}:
            errors.append(f"evolution_requirements.json: invalid toGrade {to_grade}")
        elif GRADE_ORDER[to_grade] != GRADE_ORDER[source_weapon["grade"]] + 1:
            errors.append(f"evolution_requirements.json: toGrade must be the next grade for {from_weapon_id}")
        if source_weapon.get("nextWeaponId") is not None:
            errors.append(f"evolution_requirements.json: evolution source must not also have nextWeaponId: {from_weapon_id}")
        for material_id in row["requiredMaterials"]:
            if material_id not in KNOWN_MATERIAL_IDS:
                errors.append(f"evolution_requirements.json: unknown materialId {material_id} for {from_weapon_id}")
            elif material_id not in accessible_reward_materials_by_grade.get(source_weapon["grade"], set()):
                errors.append(
                    "evolution_requirements.json: "
                    f"required material {material_id} for {from_weapon_id} is not available before the grade cap"
                )
        for template_id in row["requiredWeapons"]:
            if not (template_id.startswith("{lineage}_") or template_id.startswith("{gate}_")):
                errors.append(f"evolution_requirements.json: required weapon must start with {{lineage}}_ or {{gate}}_: {template_id}")
                continue
            requirement_id = template_id.split("_", 1)[1]
            if requirement_id.endswith("_or_higher"):
                base_id = requirement_id[: -len("_or_higher")]
                if base_id not in weapon_id_set:
                    errors.append(f"evolution_requirements.json: unknown range weapon base {requirement_id}")
            elif requirement_id not in weapon_id_set:
                errors.append(f"evolution_requirements.json: unknown required weapon {requirement_id}")

    errors.extend(validate_lineages(weapon_id_set))
    errors.extend(validate_sword_options())
    errors.extend(validate_forms())
    errors.extend(validate_codex())
    errors.extend(validate_raids())
    errors.extend(validate_hunting_grounds())
    errors.extend(validate_facilities())
    errors.extend(validate_missions())
    errors.extend(validate_economy())
    errors.extend(validate_minigames())

    materials = load_json(DATA_DIR / "materials.json")
    material_ids = [row["id"] for row in materials]
    if len(material_ids) != len(set(material_ids)):
        errors.append("materials.json: duplicate material ids detected")
    expected_materials = KNOWN_MATERIAL_IDS | {"gold"}
    if set(material_ids) != expected_materials:
        errors.append(f"materials.json: ids must match the known materials, missing {sorted(expected_materials - set(material_ids))}, "
                      f"extra {sorted(set(material_ids) - expected_materials)}")

    special_items = load_json(DATA_DIR / "special_items.json")
    special_ids = [item["id"] for item in special_items]
    special_id_set = set(special_ids)
    if len(special_ids) != len(set(special_ids)):
        errors.append("special_items.json: duplicate item ids detected")

    item_prices = load_json(DATA_DIR / "item_purchase_prices.json")
    item_price_ids = set()
    for row in item_prices:
        item_id = row["itemId"]
        if item_id not in special_id_set:
            errors.append(f"item_purchase_prices.json: unknown itemId {item_id}")
        if item_id in item_price_ids:
            errors.append(f"item_purchase_prices.json: duplicate itemId {item_id}")
        item_price_ids.add(item_id)
    # Not every item is sold for gold (2026-12-08: the 13 new items have no price until shop prices are set).
    extra = sorted(item_price_ids - special_id_set)
    if extra:
        errors.append(f"item_purchase_prices.json: extra item ids {extra}")
    lineages = load_json(DATA_DIR / "lineages.json")
    for lineage in lineages:
        unlock = lineage.get("unlockItemId")
        if unlock and unlock not in special_id_set:
            errors.append(f"lineages.json: {lineage['id']} unlock item {unlock} is not in special_items.json")
        if unlock and next((i for i in special_items if i["id"] == unlock), {}).get("effect") != "lineage_unlock":
            errors.append(f"special_items.json: {unlock} must have effect lineage_unlock")

    default_save = {
        "userId": "sample-user",
        "currentWeaponId": "normal_01",
        "materials": {"gold": 100000},
        "specialItems": {},
        "weaponInventory": {"normal_01": 1},
        "lockedWeaponIds": [],
        "ownedWeaponIds": ["normal_01"],
        "unlockedWeaponShop": ["normal_01"],
        "discoveredWeaponIds": ["normal_01"],
        "highestReachedWeaponId": "normal_01",
        "pityStacks": {},
        "updatedAt": "2026-01-01T00:00:00Z",
    }
    save_schema = load_json(SCHEMA_DIR / "save_data.schema.json")
    errors.extend(validate_schema(save_schema, default_save, "save_data.schema.json(default save)"))

    return errors


MINIGAME_IDS = ["slash", "parry", "throw", "stack"]
MINIGAME_REWARD_TYPES = {
    "gold_x_enhance_cost", "protection_ticket_current", "refine_scroll_current",
    "material_region", "material_region_upper",
}


def validate_minigames() -> list:
    """data/minigames.json (copied from art/Assets/Resources/Data): the four games, grades high to low, known
    reward types the server pays (MinigameService.grant), and the same file as the art copy Unity reads."""
    errors = []
    data = load_json(DATA_DIR / "minigames.json")
    ids = [game["id"] for game in data.get("games", [])]
    if ids != MINIGAME_IDS:
        errors.append(f"minigames.json: games must be {MINIGAME_IDS}, got {ids}")
    mins = [grade["min"] for grade in data.get("grades", [])]
    if [g["grade"] for g in data.get("grades", [])] != ["S", "A", "B", "C", "F"] or mins != sorted(mins, reverse=True):
        errors.append("minigames.json: grades must be S, A, B, C, F with falling minimum scores")
    for game in data.get("games", []):
        if game.get("minPlaySeconds", 0) <= 0:
            errors.append(f"minigames.json: {game['id']} needs minPlaySeconds > 0")
        for grade, rewards in game.get("rewards", {}).items():
            for reward in rewards:
                if reward.get("type") not in MINIGAME_REWARD_TYPES:
                    errors.append(f"minigames.json: {game['id']} {grade} has unknown reward type {reward.get('type')}")
                if not 0 < reward.get("chance", 1) <= 1:
                    errors.append(f"minigames.json: {game['id']} {grade} chance must be in (0, 1]")
    art_copy = ROOT / ".docs/unity-transition/art/Assets/Resources/Data/minigames.json"
    if art_copy.exists() and load_json(art_copy) != data:
        errors.append("minigames.json: server copy differs from art/Assets/Resources/Data/minigames.json")
    return errors


LONG_MAX = 2**63 - 1


def validate_growth_curve(weapons_by_id: dict, enhance_cost_by_weapon_id: dict, sale_prices: list) -> list:
    """plan/08 골드 성장 곡선: attack power rises along every sword chain, enhance gold rises within a
    grade, and every gold value fits the server's 64-bit long."""
    errors = []
    for weapon_id, weapon in weapons_by_id.items():
        next_id = weapon.get("nextWeaponId")
        if next_id and next_id in weapons_by_id:
            if weapons_by_id[next_id]["attackPower"] <= weapon["attackPower"]:
                errors.append(f"weapons.json: attackPower must rise from {weapon_id} to {next_id}")
            same_grade = weapons_by_id[next_id]["grade"] == weapon["grade"]
            if same_grade and enhance_cost_by_weapon_id.get(next_id, 0) <= enhance_cost_by_weapon_id.get(weapon_id, 0):
                errors.append(f"enhance_costs.json: goldCost must rise from {weapon_id} to {next_id}")
    values = [("weapons.json attackPower", w["attackPower"]) for w in weapons_by_id.values()]
    values += [("enhance_costs.json goldCost", v) for v in enhance_cost_by_weapon_id.values()]
    values += [("weapon_sale_prices.json goldPrice", row["goldPrice"]) for row in sale_prices]
    for label, value in values:
        if value > LONG_MAX:
            errors.append(f"{label}: {value} does not fit a 64-bit long")
    return errors


def validate_lineages(slot_ids: set) -> list:
    """data/lineages.json: jade, ember, thunder, each naming all 27 slots; gate lineages form one cycle."""
    errors = []
    lineages = load_json(DATA_DIR / "lineages.json")
    ids = [lineage["id"] for lineage in lineages]
    if sorted(ids) != ["ember", "jade", "thunder"]:
        errors.append(f"lineages.json: expected jade, ember, thunder, got {ids}")
    gates = {}
    for lineage in lineages:
        lid = lineage["id"]
        swords = lineage.get("swords", {})
        missing = sorted(slot_ids - set(swords))
        extra = sorted(set(swords) - slot_ids)
        if missing:
            errors.append(f"lineages.json: {lid} has no name for slots {missing}")
        if extra:
            errors.append(f"lineages.json: {lid} names unknown slots {extra}")
        for slot, name in swords.items():
            for field in ("nameKo", "nameEn", "description"):
                if not str(name.get(field, "")).strip():
                    errors.append(f"lineages.json: {lid}.{slot} missing {field}")
        gates[lid] = lineage.get("gateLineage")
        if lid != "jade" and not lineage.get("unlockItemId"):
            errors.append(f"lineages.json: {lid} needs an unlockItemId")
    if set(gates.values()) != set(gates.keys()) or any(gate == lid for lid, gate in gates.items()):
        errors.append(f"lineages.json: gateLineage must cycle through the other lineages: {gates}")
    return errors


def validate_sword_options() -> list:
    """data/sword_options.json: ranges grow with grade, line counts fit the option count, refine tables line up."""
    errors = []
    data = load_json(DATA_DIR / "sword_options.json")
    grades = ["normal", "rare", "epic", "legendary"]
    options = data["options"]
    ids = [o["id"] for o in options]
    if len(ids) != len(set(ids)):
        errors.append(f"sword_options.json: duplicate option ids {ids}")
    lineages = {l["id"] for l in load_json(DATA_DIR / "lineages.json")}
    for o in options:
        for lineage in o["affinity"]:
            if lineage not in lineages:
                errors.append(f"sword_options.json: {o['id']} affinity names unknown lineage {lineage}")
        previous = None
        for g in grades:
            lo, hi = o["ranges"][g]
            if lo > hi:
                errors.append(f"sword_options.json: {o['id']}.{g} min {lo} > max {hi}")
            if previous and (lo < previous[0] or hi < previous[1]):
                errors.append(f"sword_options.json: {o['id']}.{g} range {lo}~{hi} is below the grade before")
            previous = (lo, hi)
    for g in grades:
        c = data["lineCounts"][g]
        if c["min"] > c["max"] or c["max"] > len(options):
            errors.append(f"sword_options.json: lineCounts.{g} {c} does not fit {len(options)} options")
    refine = data["refine"]
    if len(refine["successRates"]) != data["maxLevel"] or len(refine["materialAmounts"]) != data["maxLevel"]:
        errors.append("sword_options.json: refine.successRates and materialAmounts need one entry per level")
    items = {i["id"]: i for i in load_json(DATA_DIR / "special_items.json")}
    materials = {m["id"] for m in load_json(DATA_DIR / "materials.json")}
    for g in grades:
        cost = refine["byGrade"][g]
        item = items.get(cost["scrollId"])
        if not item or item.get("effect") != "option_refine" or item.get("scope") != g:
            errors.append(f"sword_options.json: refine.byGrade.{g}.scrollId must be an option_refine item for {g}")
        if cost["materialId"] not in materials:
            errors.append(f"sword_options.json: refine.byGrade.{g}.materialId {cost['materialId']} is not a material")
    essence = data["essence"]
    for key, effect in (("soulKeeperItemId", "option_keep_on_destroy"), ("graftItemId", "option_graft"),
                        ("essenceItemId", "option_essence")):
        item = items.get(essence[key])
        if not item or item.get("effect") != effect:
            errors.append(f"sword_options.json: essence.{key} must be an {effect} item")
    return errors


def validate_forms() -> list:
    """data/forms.json: plan/02 형태 — normal base/refined, rare + grand, epic/legendary + relic; chances sum to 1."""
    errors = []
    data = load_json(DATA_DIR / "forms.json")
    ids = [f["id"] for f in data["forms"]]
    if ids != ["base", "refined", "grand", "relic"]:
        errors.append(f"forms.json: forms must be base, refined, grand, relic in order, got {ids}")
    expected = {"normal": ["base", "refined"], "rare": ["base", "refined", "grand"],
                "epic": ["base", "refined", "grand", "relic"], "legendary": ["base", "refined", "grand", "relic"]}
    for grade, forms in expected.items():
        chances = data["chances"][grade]
        if sorted(chances) != sorted(forms):
            errors.append(f"forms.json: chances.{grade} must cover {forms}, got {sorted(chances)}")
        if abs(sum(chances.values()) - 1.0) > 1e-9:
            errors.append(f"forms.json: chances.{grade} sum to {sum(chances.values())}, not 1")
    return errors


def validate_codex() -> list:
    """data/codex.json: reward items exist, milestones rise."""
    errors = []
    data = load_json(DATA_DIR / "codex.json")
    items = {i["id"] for i in load_json(DATA_DIR / "special_items.json")}
    rewards = [r["items"] for r in data["entryRewards"].values()] + [m["items"] for m in data["lineageMilestones"]]
    for reward in rewards:
        for item in reward:
            if item not in items:
                errors.append(f"codex.json: unknown reward item {item}")
    percents = [m["percent"] for m in data["lineageMilestones"]]
    if percents != sorted(set(percents)):
        errors.append(f"codex.json: milestone percents must rise: {percents}")
    return errors


def validate_raids() -> list:
    """data/raids.json: 8 bosses in region order, ref slots exist, reward ids exist, seeds match lineages."""
    errors = []
    data = load_json(DATA_DIR / "raids.json")
    slots = {w["id"] for w in load_json(DATA_DIR / "weapons.json")}
    slots |= {w.split("_", 1)[1] for w in slots if w.count("_") == 2}
    items = {i["id"] for i in load_json(DATA_DIR / "special_items.json")}
    materials = {m["id"] for m in load_json(DATA_DIR / "materials.json")}
    lineages = {l["id"] for l in load_json(DATA_DIR / "lineages.json")}
    regions = [b["region"] for b in data["bosses"]]
    if regions != list(range(1, 9)):
        errors.append(f"raids.json: bosses must be regions 1..8 in order, got {regions}")
    for b in data["bosses"]:
        if b["refSlot"] not in slots:
            errors.append(f"raids.json: {b['id']} refSlot {b['refSlot']} is not a weapon slot")
        for lineage in [b["weakness"]] + b.get("phases", []):
            if lineage is not None and lineage not in lineages:
                errors.append(f"raids.json: {b['id']} names unknown lineage {lineage}")
        for m in b["chest"]["materials"]:
            if m not in materials:
                errors.append(f"raids.json: {b['id']} chest material {m} unknown")
        reward_ids = list(b["chest"]["itemChances"]) + list(b["firstClearRewards"]["items"]) + list(b["milestoneRewards"]["items"])
        for i in reward_ids:
            if i not in items and i not in materials:
                errors.append(f"raids.json: {b['id']} reward {i} unknown")
    return errors


def validate_hunting_grounds() -> list:
    """data/hunting_grounds.json: regions 1..8, unlock bosses are the previous region's raid boss."""
    errors = []
    data = load_json(DATA_DIR / "hunting_grounds.json")
    bosses = [b["id"] for b in load_json(DATA_DIR / "raids.json")["bosses"]]
    materials = {m["id"] for m in load_json(DATA_DIR / "materials.json")}
    for g in data["grounds"]:
        expected = None if g["region"] == 1 else bosses[g["region"] - 2]
        if g["unlockBossId"] != expected:
            errors.append(f"hunting_grounds.json: region {g['region']} should unlock on {expected}")
        if g["materialId"] not in materials:
            errors.append(f"hunting_grounds.json: region {g['region']} material {g['materialId']} unknown")
        items = {i["id"] for i in load_json(DATA_DIR / "special_items.json")}
        for rid in list(g["chest"]["materials"]) + list(g["chest"]["chances"]):
            if rid not in materials and rid not in items:
                errors.append(f"hunting_grounds.json: region {g['region']} chest reward {rid} unknown")
    if [g["region"] for g in data["grounds"]] != list(range(1, 9)):
        errors.append("hunting_grounds.json: regions must be 1..8 in order")
    return errors


def validate_facilities() -> list:
    """data/facilities.json: unlock bosses exist, band materials exist."""
    errors = []
    data = load_json(DATA_DIR / "facilities.json")
    bosses = {b["id"] for b in load_json(DATA_DIR / "raids.json")["bosses"]}
    materials = {m["id"] for m in load_json(DATA_DIR / "materials.json")}
    for f in data["facilities"]:
        if f["unlockBossId"] is not None and f["unlockBossId"] not in bosses:
            errors.append(f"facilities.json: {f['id']} unlock boss {f['unlockBossId']} unknown")
    for m in data["upgradeCost"]["materialByBand"]:
        if m not in materials:
            errors.append(f"facilities.json: band material {m} unknown")
    return errors


def validate_missions() -> list:
    """data/missions.json: unique ids, reward items exist."""
    errors = []
    data = load_json(DATA_DIR / "missions.json")
    items = {i["id"] for i in load_json(DATA_DIR / "special_items.json")}
    ids = [m["id"] for m in data["daily"] + data["weekly"]]
    if len(ids) != len(set(ids)):
        errors.append(f"missions.json: duplicate mission ids {ids}")
    rewards = [m["reward"] for m in data["daily"] + data["weekly"]] + [data["dailyAll"], data["weeklyAll"]] + data["attendance"]
    for reward in rewards:
        for item in reward["items"]:
            if item not in items:
                errors.append(f"missions.json: unknown reward item {item}")
    return errors


def validate_economy() -> list:
    """data/economy.json: anchors are slots and the target seconds never fall along the slots."""
    errors = []
    anchors = load_json(DATA_DIR / "economy.json")["secondsPerEnhanceAnchors"]
    order = [w["id"] for w in load_json(DATA_DIR / "weapons.json")]
    for slot in anchors:
        if slot not in order:
            errors.append(f"economy.json: anchor {slot} is not a slot")
    values = [anchors[s] for s in sorted(anchors, key=lambda s: order.index(s) if s in order else 0)]
    if any(b < a for a, b in zip(values, values[1:])):
        errors.append(f"economy.json: seconds per enhance must not fall along the slots: {values}")
    return errors


def main() -> int:
    parser = argparse.ArgumentParser(description="Validate Sword Forge JSON schemas and cross-file references.")
    parser.parse_args()

    errors: list[str] = []
    for data_filename, schema_filename in SCHEMAS.items():
        errors.extend(validate_schema_file(schema_filename, data_filename))
    errors.extend(cross_validate())

    if errors:
        print("validation failed:")
        for error in errors:
            print(f"- {error}")
        return 1

    print("all JSON schemas and cross-file checks passed")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
