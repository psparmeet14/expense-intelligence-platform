package com.xpsb.eip.categorization.enrich;

import com.xpsb.eip.categorization.SubcategoryCatalog;
import com.xpsb.eip.domain.CategorySubcategoryRow;
import com.xpsb.eip.repository.CategorySubcategoryRepository;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Reads the closed taxonomy from {@code category_subcategory} once and caches it —
 * reference data that doesn't change during a run. All profiles: the enrich batch
 * constrains prompts with it, and the review write path (normal boot) validates
 * confirmed subcategories against it.
 */
@Component
public class JpaSubcategoryCatalog implements SubcategoryCatalog {

    private final CategorySubcategoryRepository repository;
    private volatile Map<String, Set<String>> cache;

    public JpaSubcategoryCatalog(CategorySubcategoryRepository repository) {
        this.repository = repository;
    }

    @Override
    public Set<String> allowedFor(String category) {
        return cache().getOrDefault(category, Set.of());
    }

    private Map<String, Set<String>> cache() {
        Map<String, Set<String>> local = cache;
        if (local == null) {
            synchronized (this) {
                if (cache == null) {
                    cache = load();
                }
                local = cache;
            }
        }
        return local;
    }

    private Map<String, Set<String>> load() {
        Map<String, Set<String>> map = new HashMap<>();
        for (CategorySubcategoryRow row : repository.findAll()) {
            map.computeIfAbsent(row.getCategory(), k -> new HashSet<>()).add(row.getSubcategory());
        }
        map.replaceAll((k, v) -> Set.copyOf(v));
        return Map.copyOf(map);
    }
}
