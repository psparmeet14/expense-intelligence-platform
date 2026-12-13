package com.xpsb.eip.repository;

import com.xpsb.eip.domain.SetAside;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface SetAsideRepository extends JpaRepository<SetAside, Long> {

    List<SetAside> findAllByOrderByIdAsc();
}
