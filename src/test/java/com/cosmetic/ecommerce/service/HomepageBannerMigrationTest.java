package com.cosmetic.ecommerce.service;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;

import java.sql.DriverManager;

import static org.junit.jupiter.api.Assertions.assertEquals;

class HomepageBannerMigrationTest {
    private static final String PAYMENT_URL = "https://res.cloudinary.com/eey3dxc5/image/upload/v1798114341/sekkinlk/banners/08b018b0-5d55-47f7-a18d-49bf10a839db.webp";
    private static final String BEAUTY_URL = "https://res.cloudinary.com/eey3dxc5/image/upload/v1798114343/sekkinlk/banners/41df5014-5933-413c-9591-017682e5bc8f.webp";

    @Test void registersBothCloudinaryBannersWithoutDuplicateSeedRows() throws Exception {
        try (var connection = DriverManager.getConnection("jdbc:h2:mem:banner-migration;MODE=PostgreSQL")) {
            var migration = new FileSystemResource("docs/migrations/2026-12-17-homepage-banners.sql");
            ScriptUtils.executeSqlScript(connection, migration);
            ScriptUtils.executeSqlScript(connection, migration);

            try (var statement = connection.createStatement();
                 var rows = statement.executeQuery("SELECT image_url FROM homepage_banners ORDER BY sort_order")) {
                rows.next();
                assertEquals(PAYMENT_URL, rows.getString(1));
                rows.next();
                assertEquals(BEAUTY_URL, rows.getString(1));
                assertEquals(false, rows.next());
            }
        }
    }

    @Test void updatesOldBannerImagesWithoutReplacingAdminEditedImages() throws Exception {
        try (var connection = DriverManager.getConnection("jdbc:h2:mem:banner-upgrade;MODE=PostgreSQL")) {
            var migration = new FileSystemResource("docs/migrations/2026-12-17-homepage-banners.sql");
            ScriptUtils.executeSqlScript(connection, migration);
            try (var statement = connection.createStatement()) {
                statement.executeUpdate("UPDATE homepage_banners SET image_url = '/banners/payment-options.png' WHERE title = 'Payment options'");
                statement.executeUpdate("UPDATE homepage_banners SET image_url = 'https://example.com/admin-choice.webp' WHERE title = 'Beauty brands'");
            }
            ScriptUtils.executeSqlScript(connection, migration);

            try (var statement = connection.createStatement();
                 var rows = statement.executeQuery("SELECT image_url FROM homepage_banners ORDER BY sort_order")) {
                rows.next();
                assertEquals(PAYMENT_URL, rows.getString(1));
                rows.next();
                assertEquals("https://example.com/admin-choice.webp", rows.getString(1));
                assertEquals(false, rows.next());
            }
        }
    }
}
