package io.github.biglv666.mybatisschema.script;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ChecksumTest {

    @Test
    void extractSqlBodyShouldRemoveLeadingCommentsAndNormalizeLineEndings() {
        String file = "-- 警告\r\n-- 版本: V1\r\n-- ========\r\nCREATE TABLE `user` (`id` BIGINT);\r\n"
                + "ALTER TABLE `user` ADD COLUMN `name` VARCHAR(64);\r\n\r\n";
        String body = Checksum.extractSqlBody(file);
        assertEquals("CREATE TABLE `user` (`id` BIGINT);\nALTER TABLE `user` ADD COLUMN `name` VARCHAR(64);", body);
    }

    @Test
    void checksumShouldIgnoreHeaderChangesButDetectSqlChanges() {
        String a = "-- 警告\n-- 版本: V1\nSELECT 1;\n";
        String b = "-- 改了头部注释\n-- 版本: 其他\nSELECT 1;\n";
        String c = "-- 警告\n-- 版本: V1\nSELECT 2;\n";
        assertEquals(Checksum.bodyChecksum(a), Checksum.bodyChecksum(b));
        assertNotEquals(Checksum.bodyChecksum(a), Checksum.bodyChecksum(c));
    }

    @Test
    void sha256ShouldBeLowerHex64() {
        String hash = Checksum.sha256("abc");
        assertEquals(64, hash.length());
        assertTrue(hash.matches("^[0-9a-f]{64}$"));
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", hash);
    }
}
