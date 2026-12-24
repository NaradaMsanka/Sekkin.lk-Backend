package com.cosmetic.ecommerce.service;

import com.cosmetic.ecommerce.entity.HomepageBanner;
import com.cosmetic.ecommerce.repository.HomepageBannerRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;

import java.net.URI;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

@Service
public class HomepageBannerService {
    private static final Logger log = LoggerFactory.getLogger(HomepageBannerService.class);
    private final HomepageBannerRepository banners;
    private final CloudinaryService cloudinary;

    public HomepageBannerService(HomepageBannerRepository banners, CloudinaryService cloudinary) {
        this.banners = banners;
        this.cloudinary = cloudinary;
    }

    public record BannerData(Long id, String title, String imageUrl, String mobileImageUrl,
                             String altText, boolean active, int sortOrder) {}
    public record BannerUpdate(String title, String imageUrl, String mobileImageUrl,
                               String altText, boolean active) {}

    @Transactional(readOnly = true)
    public List<BannerData> publicBanners() {
        return banners.findByActiveTrueOrderBySortOrderAscIdAsc().stream().map(this::toData).toList();
    }

    @Transactional(readOnly = true)
    public List<BannerData> adminBanners() {
        return banners.findAllByOrderBySortOrderAscIdAsc().stream().map(this::toData).toList();
    }

    @Transactional
    public BannerData create(BannerUpdate request) {
        HomepageBanner banner = new HomepageBanner();
        updateFields(banner, request);
        int last = banners.findAllByOrderBySortOrderAscIdAsc().stream()
                .mapToInt(HomepageBanner::getSortOrder).max().orElse(0);
        banner.setSortOrder(last + 1);
        return toData(banners.save(banner));
    }

    @Transactional
    public BannerData update(Long id, BannerUpdate request) {
        HomepageBanner banner = banners.findById(id).orElseThrow(() -> missing(id));
        String oldImageUrl = banner.getImageUrl();
        String oldMobileImageUrl = banner.getMobileImageUrl();
        updateFields(banner, request);
        BannerData result = toData(banners.save(banner));
        cleanupAfterCommit(oldImageUrl, oldMobileImageUrl);
        return result;
    }

    @Transactional
    public void delete(Long id) {
        HomepageBanner banner = banners.findById(id).orElseThrow(() -> missing(id));
        String oldImageUrl = banner.getImageUrl();
        String oldMobileImageUrl = banner.getMobileImageUrl();
        banners.delete(banner);
        cleanupAfterCommit(oldImageUrl, oldMobileImageUrl);
    }

    @Transactional
    public List<BannerData> move(Long id, String direction) {
        if (!"up".equals(direction) && !"down".equals(direction)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Direction must be up or down");
        }
        List<HomepageBanner> ordered = banners.findAllByOrderBySortOrderAscIdAsc();
        int index = -1;
        for (int i = 0; i < ordered.size(); i++) {
            if (ordered.get(i).getId().equals(id)) { index = i; break; }
        }
        if (index < 0) throw missing(id);
        int neighbor = index + ("up".equals(direction) ? -1 : 1);
        if (neighbor >= 0 && neighbor < ordered.size()) {
            HomepageBanner current = ordered.get(index);
            HomepageBanner other = ordered.get(neighbor);
            // Renumber so moving also works if older rows have duplicate or gapped positions.
            ordered.remove(index);
            ordered.add(neighbor, current);
            for (int i = 0; i < ordered.size(); i++) ordered.get(i).setSortOrder(i + 1);
            banners.saveAll(ordered);
        }
        return ordered.stream().map(this::toData).toList();
    }

    private void updateFields(HomepageBanner banner, BannerUpdate request) {
        if (request == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Banner details are required");
        String title = trimmed(request.title());
        String altText = trimmed(request.altText());
        if (title.isEmpty() || title.length() > 120 || altText.isEmpty() || altText.length() > 180) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Enter a title and image description");
        }
        banner.setTitle(title);
        banner.setAltText(altText);
        banner.setImageUrl(validImage(request.imageUrl(), true));
        banner.setMobileImageUrl(validImage(request.mobileImageUrl(), false));
        banner.setActive(request.active());
    }

    private String validImage(String raw, boolean required) {
        String value = trimmed(raw);
        if (value.isEmpty()) {
            if (required) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Banner image is required");
            return null;
        }
        if (value.length() > 2048) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Image URL is too long");
        if (value.startsWith("/banners/") && !value.contains("..") && !value.contains("?") && !value.contains("#")) return value;
        try {
            URI uri = URI.create(value);
            if ("https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null && uri.getUserInfo() == null
                    && uri.getFragment() == null) return value;
        } catch (IllegalArgumentException ignored) { }
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Use a secure image URL");
    }

    private static String trimmed(String value) { return value == null ? "" : value.trim(); }

    private void cleanupAfterCommit(String... oldUrls) {
        Set<String> candidates = new HashSet<>();
        for (String url : oldUrls) if (url != null && !url.isBlank()) candidates.add(url);
        if (candidates.isEmpty()) return;
        Runnable cleanup = () -> {
            try {
                Set<String> referenced = new HashSet<>();
                banners.findAll().forEach(banner -> {
                    if (banner.getImageUrl() != null) referenced.add(banner.getImageUrl());
                    if (banner.getMobileImageUrl() != null) referenced.add(banner.getMobileImageUrl());
                });
                candidates.stream().filter(url -> !referenced.contains(url)).forEach(cloudinary::deleteUnusedBanner);
            } catch (RuntimeException ex) {
                log.warn("Banner image cleanup deferred; banner data was saved successfully.");
            }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCommit() { cleanup.run(); }
            });
        } else {
            cleanup.run();
        }
    }

    private static ResponseStatusException missing(Long id) {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Banner not found");
    }
    private BannerData toData(HomepageBanner banner) {
        return new BannerData(banner.getId(), banner.getTitle(), banner.getImageUrl(),
                banner.getMobileImageUrl(), banner.getAltText(), banner.isActive(), banner.getSortOrder());
    }
}
