package com.sparta.springdeliverymini.repository;

import com.sparta.springdeliverymini.entity.Menu;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface MenuRepository extends JpaRepository<Menu, Long> {
    Optional<Menu> findByIdAndDeletedFalse(Long id);

    Slice<Menu> findAllByDeletedFalse(Pageable pageable);

    // 없거나 삭제된 메뉴는 빠지므로 요청한 개수와 비교해야 한다
    List<Menu> findAllByIdInAndDeletedFalse(Collection<Long> ids);
}
