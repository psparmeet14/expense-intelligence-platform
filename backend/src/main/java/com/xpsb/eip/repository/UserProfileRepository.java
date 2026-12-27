package com.xpsb.eip.repository;

import com.xpsb.eip.domain.UserProfile;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;

/** The singleton profile row lives at id=1 (see V5). */
public interface UserProfileRepository extends JpaRepository<UserProfile, Integer> {

    int SINGLETON_ID = 1;

    /**
     * The owner has saved the monthly commitments (Phase 13.3), for the first time in {@code month}
     * if this is the first save (13.4). Leaves {@code version} alone: it
     * guards the profile form's fields, and this flag isn't one of them.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "UPDATE user_profile SET commitments_set = TRUE,"
            + " commitments_since = COALESCE(commitments_since, :month) WHERE id = 1", nativeQuery = true)
    int markCommitmentsSet(@Param("month") LocalDate month);

    /** "Nothing since" (Phase 13.4): everything up to {@code day} is logged. Leaves the version alone too. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "UPDATE user_profile SET caught_up_to = :day WHERE id = 1", nativeQuery = true)
    int markCaughtUp(@Param("day") LocalDate day);
}
