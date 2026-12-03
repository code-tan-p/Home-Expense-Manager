package com.homeexpense.repository;

import java.util.List;

import com.homeexpense.model.RoutineSlot;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RoutineSlotRepository extends JpaRepository<RoutineSlot, Long> {

    List<RoutineSlot> findByWorkerIdOrderByIdAsc(Long workerId);
}
