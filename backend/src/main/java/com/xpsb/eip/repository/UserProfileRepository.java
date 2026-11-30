package com.xpsb.eip.repository;

import com.xpsb.eip.domain.UserProfile;
import org.springframework.data.jpa.repository.JpaRepository;

/** The singleton profile row lives at id=1 (see V5). */
public interface UserProfileRepository extends JpaRepository<UserProfile, Integer> {

    int SINGLETON_ID = 1;
}
