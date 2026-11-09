package com.ssafy.nightingale.ward.repository;

import com.ssafy.nightingale.ward.domain.Ward;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface WardRepository extends JpaRepository<Ward, UUID> {

  Optional<Ward> findByCode(String code);

  List<Ward> findAllByOrderByCodeAsc();

  /** 병동 행을 잠근다. 같은 병동의 배치 등록을 한 번에 하나씩 처리할 때 쓴다 */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select w from Ward w where w.code = :code")
  Optional<Ward> findByCodeForUpdate(String code);
}
