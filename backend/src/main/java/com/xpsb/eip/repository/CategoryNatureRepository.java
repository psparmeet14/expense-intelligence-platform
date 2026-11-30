package com.xpsb.eip.repository;

import com.xpsb.eip.domain.CategoryNature;
import org.springframework.data.jpa.repository.JpaRepository;

/** Tiny reference table (~19 rows) — loaded whole and mapped in Java (NatureClassifier). */
public interface CategoryNatureRepository extends JpaRepository<CategoryNature, CategoryNature.Key> {
}
