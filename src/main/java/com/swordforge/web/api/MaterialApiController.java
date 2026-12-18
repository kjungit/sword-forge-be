package com.swordforge.web.api;

import com.swordforge.application.material.MaterialCatalogService;
import com.swordforge.common.api.ApiResponse;
import com.swordforge.domain.material.MaterialDefinition;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Material catalog for the 보관함 재료 tab: names, descriptions, where they drop, what they are for. */
@RestController
@RequestMapping("/api/v1/materials")
public class MaterialApiController {

    private final MaterialCatalogService materialCatalogService;

    public MaterialApiController(MaterialCatalogService materialCatalogService) {
        this.materialCatalogService = materialCatalogService;
    }

    @GetMapping
    public ApiResponse<List<MaterialDefinition>> findAll() {
        return ApiResponse.ok(materialCatalogService.findAll());
    }

    @GetMapping("/{materialId}")
    public ApiResponse<MaterialDefinition> findById(@PathVariable String materialId) {
        return ApiResponse.ok(materialCatalogService.findById(materialId));
    }
}
