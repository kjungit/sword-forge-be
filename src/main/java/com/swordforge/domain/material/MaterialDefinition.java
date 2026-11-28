package com.swordforge.domain.material;

import java.util.List;

/** One material (data/materials.json): name, look, where it drops and what it is spent on. Display text only. */
public record MaterialDefinition(
        String id,
        String nameKo,
        String description,
        List<String> sources,
        List<String> uses
) {
}
