package com.cvinsight.config;

import com.cvinsight.entities.enums.Role;
import com.cvinsight.respositories.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Old schemas often used MySQL ENUM('USER','ADMIN') or a short VARCHAR for role.
 * Inserting CANDIDATE/RECRUITER then fails with "Data truncated for column 'role'".
 * Widen columns to VARCHAR(32) and map legacy USER → CANDIDATE.
 */
@Slf4j
@Component
@Order(1)
@RequiredArgsConstructor
public class RoleMigrationRunner implements ApplicationRunner {
    private final JdbcTemplate jdbcTemplate;
    private final UserRepository userRepository;

    @Override
    public void run(ApplicationArguments args) {
        widenRoleColumn("users");
        widenRoleColumn("pending_registration");
        widenAuthProviderColumn("users");
        widenAuthProviderColumn("pending_registration");
        widenProfileImageColumn();

        try {
            jdbcTemplate.update("UPDATE users SET role = 'CANDIDATE' WHERE role IN ('USER', 'User', 'user')");
            jdbcTemplate.update(
                    "UPDATE pending_registration SET role = 'CANDIDATE' WHERE role IN ('USER', 'User', 'user')");
        } catch (Exception ex) {
            log.debug("Role value migration skipped: {}", ex.getMessage());
        }

        userRepository.findAll().forEach(user -> {
            boolean dirty = false;
            if (user.getRole() == null) {
                user.setRole(Role.CANDIDATE);
                dirty = true;
            }
            if (user.getStatus() == null || user.getStatus().isBlank()) {
                user.setStatus("Active");
                dirty = true;
            }
            if (dirty) {
                userRepository.save(user);
            }
        });

        // Ensure project owner account is Admin
        try {
            int updated = jdbcTemplate.update(
                    "UPDATE users SET role = 'ADMIN', status = 'Active' WHERE LOWER(email) = ?",
                    "swayantamrakar612@gmail.com"
            );
            if (updated > 0) {
                log.info("Promoted swayantamrakar612@gmail.com to ADMIN ({} row(s))", updated);
            } else {
                log.warn("No user found with email swayantamrakar612@gmail.com to promote to ADMIN");
            }
        } catch (Exception ex) {
            log.warn("Could not promote admin email: {}", ex.getMessage());
        }

        // Ensure recruiter demo account
        try {
            int updated = jdbcTemplate.update(
                    """
                    UPDATE users SET role = 'RECRUITER', status = 'Active'
                    WHERE LOWER(email) IN (?, ?)
                       OR LOWER(email) LIKE ?
                    """,
                    "tamrakarswayan@gmail.com",
                    "tamrakarswayan.com",
                    "%@tamrakarswayan.com"
            );
            if (updated > 0) {
                log.info("Promoted tamrakarswayan account(s) to RECRUITER ({} row(s))", updated);
            } else {
                log.warn("No user found matching tamrakarswayan to promote to RECRUITER");
            }
        } catch (Exception ex) {
            log.warn("Could not promote recruiter email: {}", ex.getMessage());
        }
    }

    private void widenRoleColumn(String table) {
        try {
            jdbcTemplate.execute("ALTER TABLE " + table + " MODIFY COLUMN role VARCHAR(32) NULL");
            log.info("Ensured {}.role is VARCHAR(32)", table);
        } catch (Exception ex) {
            log.debug("Could not alter {}.role: {}", table, ex.getMessage());
        }
    }

    private void widenAuthProviderColumn(String table) {
        try {
            jdbcTemplate.execute("ALTER TABLE " + table + " MODIFY COLUMN auth_provider VARCHAR(32) NULL");
        } catch (Exception ex) {
            log.debug("Could not alter {}.auth_provider: {}", table, ex.getMessage());
        }
    }

    /**
     * Avatars now live on Cloudinary; DB keeps only the URL.
     * Clear legacy base64 blobs, then shrink the column to VARCHAR(512).
     */
    private void widenProfileImageColumn() {
        try {
            jdbcTemplate.update(
                    "UPDATE users SET profile_image = NULL " +
                            "WHERE profile_image LIKE 'data:%' OR CHAR_LENGTH(profile_image) > 512"
            );
            jdbcTemplate.execute("ALTER TABLE users MODIFY COLUMN profile_image VARCHAR(512) NULL");
            log.info("Ensured users.profile_image stores Cloudinary URLs (VARCHAR(512))");
        } catch (Exception ex) {
            log.warn("Could not migrate users.profile_image: {}", ex.getMessage());
        }
    }
}
