package com.xpsb.eip.repository;

import com.xpsb.eip.domain.Salary;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface SalaryRepository extends JpaRepository<Salary, LocalDate> {

    /** The salary in effect on the given date (effective_to NULL = still active). */
    @Query("""
            SELECT s FROM Salary s
            WHERE s.effectiveFrom <= :onDate
              AND (s.effectiveTo IS NULL OR s.effectiveTo >= :onDate)
            """)
    Optional<Salary> activeOn(@Param("onDate") LocalDate onDate);

    /** Rows that only start after {@code date} (a change from {@code date} replaces them). */
    @Query("SELECT s FROM Salary s WHERE s.effectiveFrom > :date")
    List<Salary> startingAfter(@Param("date") LocalDate date);
}
