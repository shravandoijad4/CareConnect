package com.careconnect.patient_service.provisioning;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import javax.sql.DataSource;

import org.springframework.security.crypto.password.PasswordEncoder;

import com.careconnect.patient_service.exception.DuplicateClinicSlugException;
import com.careconnect.patient_service.exception.DuplicateUserEmailException;
import com.careconnect.patient_service.logging.RequestContext;

import tools.jackson.databind.json.JsonMapper;

public class ClinicProvisioningService {

    public static final String SLUG_PATTERN = "^[a-z0-9]+(-[a-z0-9]+)*$";
    public static final int MIN_SLUG_LENGTH = 3;
    public static final int MAX_SLUG_LENGTH = 63;
    public static final int MIN_PASSWORD_LENGTH = 8;
    public static final int MAX_PASSWORD_LENGTH = 72;
    public static final int MAX_NAME_LENGTH = 200;
    public static final int MAX_EMAIL_LENGTH = 100;

    public static final Set<String> RESERVED_SLUGS = Set.of(
            "www", "api", "admin", "app", "apps", "default", "mail", "smtp", "ftp", "root",
            "support", "help", "status", "static", "assets", "cdn", "docs", "blog", "about",
            "test", "dev", "staging", "prod", "production", "demo", "login", "logout", "auth",
            "register", "signup", "gateway", "eureka", "swagger", "actuator", "health", "metrics",
            "clinic", "clinics", "patient", "patients", "doctor", "doctors", "user", "users",
            "appointment", "appointments", "billing", "careconnect", "localhost", "null", "undefined");

    private static final Pattern SLUG = Pattern.compile(SLUG_PATTERN);
    private static final String UNIQUE_VIOLATION = "23505";

    private static final String FIND_CLINIC = "SELECT id FROM clinics WHERE slug = ?";
    private static final String FIND_USER = "SELECT id FROM users WHERE email = ?";
    private static final String INSERT_CLINIC = """
            INSERT INTO clinics (name, slug, enabled, created_at)
            VALUES (?, ?, FALSE, CURRENT_TIMESTAMP)
            RETURNING id""";
    private static final String INSERT_ADMIN = """
            INSERT INTO users (email, password_hash, full_name, role, enabled, clinic_id, created_at)
            VALUES (?, ?, ?, 'ADMIN', TRUE, ?, CURRENT_TIMESTAMP)
            RETURNING id""";
    private static final String INSERT_AUDIT = """
            INSERT INTO audit_logs
                (action, entity_type, entity_id, performed_by, clinic_id, request_id, ip_address, details, created_at)
            VALUES ('CREATE', 'CLINIC', ?, ?, ?, ?, ?, ?, CURRENT_TIMESTAMP)""";
    private static final String SET_CLINIC = "SELECT set_config('app.clinic_id', ?, TRUE)";

    private final DataSource ownerDataSource;
    private final PasswordEncoder passwordEncoder;
    private final JsonMapper jsonMapper;

    public ClinicProvisioningService(DataSource ownerDataSource,
                                     PasswordEncoder passwordEncoder,
                                     JsonMapper jsonMapper) {
        this.ownerDataSource = ownerDataSource;
        this.passwordEncoder = passwordEncoder;
        this.jsonMapper = jsonMapper;
    }

    public ProvisionedClinic provision(NewClinic request, ClinicProvisioningSource source) {
        String slug = required(request.slug(), "clinic slug").trim().toLowerCase();
        String name = required(request.name(), "clinic name").trim();
        String adminEmail = required(request.adminEmail(), "admin email").trim().toLowerCase();
        String adminName = required(request.adminName(), "admin name").trim();
        String adminPassword = required(request.adminPassword(), "admin password");

        validate(slug, name, adminEmail, adminName, adminPassword);

        String passwordHash = passwordEncoder.encode(adminPassword);
        return insert(slug, name, adminEmail, adminName, passwordHash, source);
    }

    private void validate(String slug, String name, String adminEmail, String adminName, String adminPassword) {
        if (slug.length() < MIN_SLUG_LENGTH || slug.length() > MAX_SLUG_LENGTH || !SLUG.matcher(slug).matches()) {
            throw new ClinicProvisioningException(
                    "Clinic address '" + slug + "' is not usable. It becomes part of a hostname, so it must be "
                            + "lowercase letters, digits and single inner hyphens only (for example 'sunrise-clinic'), "
                            + MIN_SLUG_LENGTH + " to " + MAX_SLUG_LENGTH + " characters.");
        }
        if (RESERVED_SLUGS.contains(slug)) {
            throw new ClinicProvisioningException("Clinic address '" + slug + "' is reserved. Choose another.");
        }
        if (name.length() > MAX_NAME_LENGTH) {
            throw new ClinicProvisioningException("Clinic name must be at most " + MAX_NAME_LENGTH + " characters");
        }
        if (adminEmail.length() > MAX_EMAIL_LENGTH || adminEmail.indexOf('@') < 1
                || adminEmail.indexOf('@') == adminEmail.length() - 1) {
            throw new ClinicProvisioningException("Admin email is not an email address of at most "
                    + MAX_EMAIL_LENGTH + " characters");
        }
        if (adminName.length() > MAX_NAME_LENGTH) {
            throw new ClinicProvisioningException("Admin name must be at most " + MAX_NAME_LENGTH + " characters");
        }
        if (adminPassword.length() < MIN_PASSWORD_LENGTH || adminPassword.length() > MAX_PASSWORD_LENGTH) {
            throw new ClinicProvisioningException("Admin password must be between " + MIN_PASSWORD_LENGTH
                    + " and " + MAX_PASSWORD_LENGTH + " characters");
        }
    }

    private ProvisionedClinic insert(String slug, String name, String adminEmail, String adminName,
                                     String passwordHash, ClinicProvisioningSource source) {
        try (Connection connection = ownerDataSource.getConnection()) {
            boolean autoCommit = connection.getAutoCommit();
            connection.setAutoCommit(false);
            try {
                if (findId(connection, FIND_CLINIC, slug) != null) {
                    throw new DuplicateClinicSlugException();
                }
                if (findId(connection, FIND_USER, adminEmail) != null) {
                    throw new DuplicateUserEmailException();
                }

                long clinicId = insertReturningId(connection, INSERT_CLINIC, name, slug);
                try (PreparedStatement statement = connection.prepareStatement(SET_CLINIC)) {
                    statement.setString(1, Long.toString(clinicId));
                    statement.execute();
                }
                long adminId = insertReturningId(connection, INSERT_ADMIN,
                        adminEmail, passwordHash, adminName, clinicId);
                audit(connection, clinicId, adminEmail, slug, name, source);

                connection.commit();
                return new ProvisionedClinic(clinicId, slug, name, adminId, adminEmail);
            } catch (RuntimeException | SQLException e) {
                connection.rollback();
                throw e;
            } finally {
                connection.setAutoCommit(autoCommit);
            }
        } catch (SQLException e) {
            throw translate(e);
        }
    }

    private void audit(Connection connection, long clinicId, String adminEmail, String slug, String name,
                       ClinicProvisioningSource source) throws SQLException {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("slug", slug);
        details.put("name", name);
        details.put("enabled", false);
        details.put("source", source.name());

        try (PreparedStatement statement = connection.prepareStatement(INSERT_AUDIT)) {
            statement.setLong(1, clinicId);
            statement.setString(2, adminEmail);
            statement.setLong(3, clinicId);
            statement.setString(4, RequestContext.requestId());
            statement.setString(5, RequestContext.clientIp());
            statement.setString(6, jsonMapper.writeValueAsString(details));
            statement.executeUpdate();
        }
    }

    private static RuntimeException translate(SQLException e) {
        if (UNIQUE_VIOLATION.equals(e.getSQLState())) {
            String message = String.valueOf(e.getMessage());
            if (message.contains("clinics_slug")) {
                return new DuplicateClinicSlugException();
            }
            if (message.contains("users_email")) {
                return new DuplicateUserEmailException();
            }
        }
        return new IllegalStateException("Clinic registration failed, nothing was created", e);
    }

    private static Long findId(Connection connection, String sql, String key) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, key);
            try (ResultSet rs = statement.executeQuery()) {
                return rs.next() ? rs.getLong(1) : null;
            }
        }
    }

    private static long insertReturningId(Connection connection, String sql, Object... values) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            for (int i = 0; i < values.length; i++) {
                statement.setObject(i + 1, values[i]);
            }
            try (ResultSet rs = statement.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            }
        }
    }

    private static String required(String value, String what) {
        if (value == null || value.isBlank()) {
            throw new ClinicProvisioningException("Missing " + what);
        }
        return value;
    }
}
