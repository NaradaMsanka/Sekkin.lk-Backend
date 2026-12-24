package com.cosmetic.ecommerce.security;

import com.cosmetic.ecommerce.config.JwtFilter;
import com.cosmetic.ecommerce.config.SecurityConfig;
import com.cosmetic.ecommerce.controller.HomepageBannerController;
import com.cosmetic.ecommerce.entity.User;
import com.cosmetic.ecommerce.repository.UserRepository;
import com.cosmetic.ecommerce.service.CloudinaryService;
import com.cosmetic.ecommerce.service.HomepageBannerService;
import com.cosmetic.ecommerce.util.JwtUtil;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(controllers = HomepageBannerController.class,
        properties = "security.jwt.secret=synthetic-banner-security-test-key-000000")
@Import({SecurityConfig.class, JwtFilter.class, JwtUtil.class})
class HomepageBannerSecurityTest {
    @Autowired MockMvc mvc;
    @Autowired JwtUtil jwt;
    @MockBean UserRepository users;
    @MockBean HomepageBannerService banners;
    @MockBean CloudinaryService cloudinary;

    private String bearer(String email, String role) {
        User user = new User();
        user.setEmail(email);
        user.setRole(role);
        when(users.findByEmail(email)).thenReturn(user);
        return "Bearer " + jwt.generateToken(email, role);
    }

    @Test void storefrontCanReadOnlyActiveBannersWithoutSigningIn() throws Exception {
        when(banners.publicBanners()).thenReturn(List.of(new HomepageBannerService.BannerData(
                1L, "Payment options", "https://res.cloudinary.com/test/banner.png",
                null, "Payment options", true, 1)));

        mvc.perform(get("/api/store/banners"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$[0].title").value("Payment options"));
        verify(banners).publicBanners();
    }

    @Test void bannerManagementRequiresAdminAndUsesBannerUploadFolder() throws Exception {
        MockMultipartFile image = new MockMultipartFile("file", "banner.png", "image/png", new byte[]{1, 2, 3});
        mvc.perform(get("/api/admin/banners")).andExpect(status().isUnauthorized());
        mvc.perform(multipart("/api/admin/banners/upload").file(image)).andExpect(status().isUnauthorized());

        String customer = bearer("customer@example.test", "USER");
        mvc.perform(get("/api/admin/banners").header("Authorization", customer))
                .andExpect(status().isForbidden());
        mvc.perform(multipart("/api/admin/banners/upload").file(image).header("Authorization", customer))
                .andExpect(status().isForbidden());
        verifyNoInteractions(cloudinary);

        String admin = bearer("admin@example.test", "ADMIN");
        when(banners.adminBanners()).thenReturn(List.of());
        when(cloudinary.uploadBanner(any())).thenReturn(Map.of("url", "https://res.cloudinary.com/test/banner.png"));
        mvc.perform(get("/api/admin/banners").header("Authorization", admin))
                .andExpect(status().isOk());
        mvc.perform(multipart("/api/admin/banners/upload").file(image).header("Authorization", admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.url").value("https://res.cloudinary.com/test/banner.png"));
        verify(cloudinary).uploadBanner(any());

        var saved = new HomepageBannerService.BannerData(1L, "Banner",
                "https://res.cloudinary.com/test/banner.png", null, "Banner description", true, 1);
        when(banners.create(any())).thenReturn(saved);
        when(banners.update(eq(1L), any())).thenReturn(saved);
        when(banners.move(1L, "up")).thenReturn(List.of(saved));
        String body = "{\"title\":\"Banner\",\"imageUrl\":\"https://res.cloudinary.com/test/banner.png\","
                + "\"altText\":\"Banner description\",\"active\":true}";
        mvc.perform(post("/api/admin/banners").header("Authorization", admin)
                        .contentType("application/json").content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(1));
        mvc.perform(put("/api/admin/banners/1").header("Authorization", admin)
                        .contentType("application/json").content(body))
                .andExpect(status().isOk());
        mvc.perform(post("/api/admin/banners/1/move").header("Authorization", admin)
                        .param("direction", "up"))
                .andExpect(status().isOk());
        mvc.perform(delete("/api/admin/banners/1").header("Authorization", admin))
                .andExpect(status().isNoContent());
        verify(banners).delete(1L);
    }
}
