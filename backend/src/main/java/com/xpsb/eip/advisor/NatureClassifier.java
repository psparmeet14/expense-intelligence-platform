package com.xpsb.eip.advisor;

import com.xpsb.eip.domain.CategoryNature;
import com.xpsb.eip.repository.CategoryNatureRepository;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Map;

/**
 * Maps a (category, subcategory) to essential | discretionary using the seeded
 * {@code category_nature} table — a deterministic classifier, never model vibes. A
 * specific-subcategory row wins; else the category default (subcategory {@code ""}); else
 * discretionary (safe fallback for any label not yet in the seed). The tiny reference
 * table is loaded once at startup.
 */
@Component
public class NatureClassifier {

    public static final String ESSENTIAL = "essential";
    public static final String DISCRETIONARY = "discretionary";

    private final Map<String, Map<String, String>> byCategory = new HashMap<>();

    public NatureClassifier(CategoryNatureRepository repository) {
        for (CategoryNature row : repository.findAll()) {
            byCategory.computeIfAbsent(row.getCategory(), k -> new HashMap<>())
                    .put(row.getSubcategory(), row.getNature());
        }
    }

    /** essential | discretionary for a spend row. */
    public String natureOf(String category, String subcategory) {
        Map<String, String> subs = byCategory.get(category);
        if (subs == null) {
            return DISCRETIONARY;
        }
        String sub = subcategory == null ? CategoryNature.DEFAULT : subcategory;
        String hit = subs.get(sub);
        if (hit != null) {
            return hit;
        }
        return subs.getOrDefault(CategoryNature.DEFAULT, DISCRETIONARY);
    }

    public boolean isEssential(String category, String subcategory) {
        return ESSENTIAL.equals(natureOf(category, subcategory));
    }
}
