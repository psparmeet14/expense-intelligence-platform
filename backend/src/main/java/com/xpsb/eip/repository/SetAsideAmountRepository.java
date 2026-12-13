package com.xpsb.eip.repository;

import com.xpsb.eip.domain.SetAsideAmount;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface SetAsideAmountRepository extends JpaRepository<SetAsideAmount, Long> {

    /** Every amount row, oldest first per set-aside — the input to the balance replay. */
    List<SetAsideAmount> findAllByOrderBySetAsideIdAscEffectiveFromAsc();

    List<SetAsideAmount> findBySetAsideIdOrderByEffectiveFromAsc(Long setAsideId);
}
