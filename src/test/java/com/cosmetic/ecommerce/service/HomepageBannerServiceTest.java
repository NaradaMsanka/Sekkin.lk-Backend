package com.cosmetic.ecommerce.service;

import com.cosmetic.ecommerce.entity.HomepageBanner;
import com.cosmetic.ecommerce.repository.HomepageBannerRepository;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class HomepageBannerServiceTest {
    private final HomepageBannerRepository repository = mock(HomepageBannerRepository.class);
    private final CloudinaryService cloudinary = mock(CloudinaryService.class);
    private final HomepageBannerService service = new HomepageBannerService(repository, cloudinary);

    private HomepageBanner banner(long id, String imageUrl) {
        HomepageBanner banner = new HomepageBanner();
        banner.setTitle("Banner " + id);
        banner.setImageUrl(imageUrl);
        banner.setAltText("Banner description");
        banner.setActive(true);
        banner.setSortOrder((int) id);
        return banner;
    }

    @Test void publicListOnlyShowsActiveBannersInRepositoryOrder() {
        HomepageBanner first = banner(1, "https://example.com/first.png");
        HomepageBanner second = banner(2, "https://example.com/second.png");
        when(repository.findByActiveTrueOrderBySortOrderAscIdAsc()).thenReturn(List.of(first, second));

        assertEquals(List.of("Banner 1", "Banner 2"),
                service.publicBanners().stream().map(HomepageBannerService.BannerData::title).toList());
        verify(repository).findByActiveTrueOrderBySortOrderAscIdAsc();
    }

    @Test void replacedImageIsDeletedOnlyAfterCommit() {
        String oldUrl = "https://res.cloudinary.com/test/image/upload/v1/sekkinlk/banners/old.png";
        String newUrl = "https://res.cloudinary.com/test/image/upload/v1/sekkinlk/banners/new.png";
        HomepageBanner banner = banner(1, oldUrl);
        when(repository.findById(1L)).thenReturn(Optional.of(banner));
        when(repository.save(any(HomepageBanner.class))).thenAnswer(call -> call.getArgument(0));
        when(repository.findAll()).thenReturn(List.of(banner));

        TransactionSynchronizationManager.initSynchronization();
        try {
            service.update(1L, new HomepageBannerService.BannerUpdate(
                    "Updated", newUrl, null, "Updated banner", true));
            verify(cloudinary, never()).deleteUnusedBanner(any());
            TransactionSynchronizationManager.getSynchronizations().forEach(sync -> sync.afterCommit());
            verify(cloudinary).deleteUnusedBanner(oldUrl);
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test void sharedImageIsKeptWhenBannerIsDeleted() {
        String sharedUrl = "https://res.cloudinary.com/test/image/upload/v1/sekkinlk/banners/shared.png";
        HomepageBanner deleting = banner(1, sharedUrl);
        HomepageBanner remaining = banner(2, sharedUrl);
        when(repository.findById(1L)).thenReturn(Optional.of(deleting));
        when(repository.findAll()).thenReturn(List.of(remaining));

        service.delete(1L);

        verify(repository).delete(deleting);
        verify(cloudinary, never()).deleteUnusedBanner(any());
    }
}
