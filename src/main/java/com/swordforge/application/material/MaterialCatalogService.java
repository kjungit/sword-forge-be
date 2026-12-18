package com.swordforge.application.material;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.swordforge.domain.material.MaterialDefinition;
import jakarta.annotation.PostConstruct;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class MaterialCatalogService {

    private static final TypeReference<List<MaterialDefinition>> LIST_TYPE = new TypeReference<>() {};

    private final ObjectMapper objectMapper;
    private Map<String, MaterialDefinition> byId = Map.of();

    public MaterialCatalogService(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @PostConstruct
    void load() {
        try (InputStream inputStream = new ClassPathResource("data/materials.json").getInputStream()) {
            LinkedHashMap<String, MaterialDefinition> indexed = new LinkedHashMap<>();
            for (MaterialDefinition definition : objectMapper.readValue(inputStream, LIST_TYPE)) {
                if (indexed.putIfAbsent(definition.id(), definition) != null) {
                    throw new IllegalStateException("duplicate material id: " + definition.id());
                }
            }
            byId = java.util.Collections.unmodifiableMap(indexed);
        } catch (IOException ex) {
            throw new IllegalStateException("failed to load materials", ex);
        }
    }

    public List<MaterialDefinition> findAll() {
        return List.copyOf(byId.values());
    }

    public MaterialDefinition findById(String id) {
        MaterialDefinition definition = byId.get(id);
        if (definition == null) {
            throw new IllegalArgumentException("unknown material id: " + id);
        }
        return definition;
    }
}
