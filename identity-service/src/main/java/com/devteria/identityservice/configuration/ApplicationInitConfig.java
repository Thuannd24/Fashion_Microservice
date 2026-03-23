package com.devteria.identityservice.configuration;

import java.util.HashSet;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.password.PasswordEncoder;

import com.devteria.identityservice.constant.PredefinedRole;
import com.devteria.identityservice.entity.Role;
import com.devteria.identityservice.entity.User;
import com.devteria.identityservice.repository.RoleRepository;
import com.devteria.identityservice.repository.UserRepository;

import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;

@Configuration
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE) // bỏ makeFinal để @Value inject được String field
@Slf4j
public class ApplicationInitConfig {

    final PasswordEncoder passwordEncoder;

    // Cho phép cấu hình username/password admin qua cấu hình, mặc định là admin/admin (phù hợp dev)
    @Value("${app.admin.username:admin}")
    String adminUsername;

    @Value("${app.admin.password:admin}")
    String adminPassword;

    @Bean
    @ConditionalOnProperty(
            prefix = "spring",
            value = "datasource.driverClassName",
            havingValue = "com.mysql.cj.jdbc.Driver")
    ApplicationRunner applicationRunner(UserRepository userRepository, RoleRepository roleRepository) {
        log.info("Initializing application.....");
        return args -> {
            // Chỉ khởi tạo khi chưa có admin
            if (userRepository.findByUsername(adminUsername).isEmpty()) {
                // Tạo các role cơ bản nếu chưa có
                roleRepository
                        .findById(PredefinedRole.CUSTOMER_ROLE)
                        .orElseGet(() -> roleRepository.save(Role.builder()
                                .name(PredefinedRole.CUSTOMER_ROLE)
                                .description("Customer role")
                                .build()));

                roleRepository
                        .findById(PredefinedRole.OWNER_ROLE)
                        .orElseGet(() -> roleRepository.save(Role.builder()
                                .name(PredefinedRole.OWNER_ROLE)
                                .description("Owner (shop owner) role")
                                .build()));

                Role adminRole = roleRepository
                        .findById(PredefinedRole.ADMIN_ROLE)
                        .orElseGet(() -> roleRepository.save(Role.builder()
                                .name(PredefinedRole.ADMIN_ROLE)
                                .description("Admin role")
                                .build()));

                var roles = new HashSet<Role>();
                roles.add(adminRole);

                User user = User.builder()
                        .username(adminUsername)
                        .password(passwordEncoder.encode(adminPassword))
                        .roles(roles)
                        .build();

                userRepository.save(user);
                log.warn(
                        "Admin user '{}' has been created with default password from config. Please change it in production.",
                        adminUsername);
            }
            log.info("Application initialization completed .....");
        };
    }
}
