package com.homeexpense.repository;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

import com.homeexpense.model.RoutineCheck;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface RoutineCheckRepository extends JpaRepository<RoutineCheck, Long> {

    List<RoutineCheck> findBySlotIdInAndWorkDate(Collection<Long> slotIds, LocalDate workDate);

    Optional<RoutineCheck> findBySlotIdAndWorkDate(Long slotId, LocalDate workDate);

    boolean existsBySlotId(Long slotId);

    @Query("select distinct c.workDate from RoutineCheck c where c.slot.worker.id = :workerId "
            + "and c.workDate between :from and :to")
    List<LocalDate> datesWithChecks(@Param("workerId") Long workerId, @Param("from") LocalDate from, @Param("to") LocalDate to);

    @Query("select c from RoutineCheck c where c.slot.worker.id = :workerId and c.workDate between :from and :to")
    List<RoutineCheck> findForWorkerBetween(@Param("workerId") Long workerId, @Param("from") LocalDate from, @Param("to") LocalDate to);
}
