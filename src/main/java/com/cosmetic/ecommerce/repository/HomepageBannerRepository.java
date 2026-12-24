package com.cosmetic.ecommerce.repository;

import com.cosmetic.ecommerce.entity.HomepageBanner;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface HomepageBannerRepository extends JpaRepository<HomepageBanner, Long> {
    List<HomepageBanner> findAllByOrderBySortOrderAscIdAsc();
    List<HomepageBanner> findByActiveTrueOrderBySortOrderAscIdAsc();
}
