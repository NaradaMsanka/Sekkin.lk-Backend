package com.cosmetic.ecommerce.controller;

import com.cosmetic.ecommerce.service.CloudinaryService;
import com.cosmetic.ecommerce.service.HomepageBannerService;
import com.cosmetic.ecommerce.service.HomepageBannerService.BannerData;
import com.cosmetic.ecommerce.service.HomepageBannerService.BannerUpdate;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import java.util.List;
import java.util.Map;

@RestController
public class HomepageBannerController {
    private final HomepageBannerService banners;
    private final CloudinaryService cloudinary;
    public HomepageBannerController(HomepageBannerService banners, CloudinaryService cloudinary) {
        this.banners = banners;
        this.cloudinary = cloudinary;
    }

    @GetMapping("/api/store/banners")
    public ResponseEntity<List<BannerData>> publicBanners() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(banners.publicBanners());
    }

    @GetMapping("/api/admin/banners")
    @PreAuthorize("hasAuthority('ADMIN')")
    public ResponseEntity<List<BannerData>> adminBanners() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(banners.adminBanners());
    }

    @PostMapping("/api/admin/banners/upload")
    @PreAuthorize("hasAuthority('ADMIN')")
    public ResponseEntity<Map<String, String>> upload(@RequestParam("file") MultipartFile file) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(cloudinary.uploadBanner(file));
    }

    @PostMapping("/api/admin/banners")
    @PreAuthorize("hasAuthority('ADMIN')")
    public ResponseEntity<BannerData> create(@RequestBody BannerUpdate request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(banners.create(request));
    }

    @PutMapping("/api/admin/banners/{id}")
    @PreAuthorize("hasAuthority('ADMIN')")
    public ResponseEntity<BannerData> update(@PathVariable Long id, @RequestBody BannerUpdate request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(banners.update(id, request));
    }

    @DeleteMapping("/api/admin/banners/{id}")
    @PreAuthorize("hasAuthority('ADMIN')")
    public ResponseEntity<Void> delete(@PathVariable Long id) {
        banners.delete(id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/api/admin/banners/{id}/move")
    @PreAuthorize("hasAuthority('ADMIN')")
    public ResponseEntity<List<BannerData>> move(@PathVariable Long id, @RequestParam String direction) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(banners.move(id, direction));
    }
}
