package com.xpsb.eip.repository;

import com.xpsb.eip.domain.UserProfile;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

/** The singleton profile row lives at id=1 (see V5). */
public interface UserProfileRepository extends JpaRepository<UserProfile, Integer> {

    int SINGLETON_ID = 1;

    /**
     * The owner has saved the monthly commitments (Phase 13.3). Leaves {@code version} alone: it
     * guards the profile form's fields, and this flag isn't one of them.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "UPDATE user_profile SET commitments_set = TRUE WHERE id = 1", nativeQuery = true)
    int markCommitmentsSet();
}
