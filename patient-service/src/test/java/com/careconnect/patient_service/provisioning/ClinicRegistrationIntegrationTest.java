package com.careconnect.patient_service.provisioning;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import com.careconnect.patient_service.auth.JwtService;
import com.careconnect.patient_service.clinic.Clinic;
import com.careconnect.patient_service.support.TestAuth;
import com.careconnect.patient_service.support.TestDatabase;

import io.jsonwebtoken.Claims;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(properties = {
        "app.admin.email=",
        "app.admin.password=",
        "app.registration.max-per-caller=5",
        "app.registration.max-total=1000"
})
@AutoConfigureMockMvc
@Testcontainers
@ActiveProfiles("test")
class ClinicRegistrationIntegrationTest {

    @Container
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        TestDatabase.register(registry, postgres);
    }

    private static final long DEFAULT_CLINIC_ID = 1L;
    private static final String SLUG = "sunrise";
    private static final String CLINIC_NAME = "Sunrise Clinic";
    private static final String ADMIN_NAME = "Dr Rao";
    private static final String ADMIN_EMAIL = "admin@sunrise.test";
    private static final String PASSWORD = "sunrise-admin-password";

    @Autowired MockMvc mockMvc;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired JwtService jwtService;
    @Autowired ClinicProvisioningService provisioningService;
    @Autowired JsonMapper jsonMapper;

    private static JdbcTemplate ownerJdbc;

    @BeforeEach
    void reset() {
        TestAuth.clear();
        if (ownerJdbc == null) {
            ownerJdbc = TestDatabase.ownerJdbc(postgres);
        }
        TestDatabase.truncateTenantTables(ownerJdbc);
        ownerJdbc.update("delete from clinics where slug <> ?", Clinic.DEFAULT_SLUG);
        ownerJdbc.update("update clinics set enabled = true");
    }

    @Test
    void registrationCreatesOneDisabledClinicAndOneAdminInsideIt() throws Exception {
        register("198.51.100.1", body(SLUG, CLINIC_NAME, ADMIN_EMAIL, ADMIN_NAME, PASSWORD))
                .andExpect(status().isAccepted());

        Map<String, Object> clinic = ownerJdbc.queryForMap(
                "select id, name, enabled from clinics where slug = ?", SLUG);
        assertThat(clinic.get("name")).isEqualTo(CLINIC_NAME);
        assertThat(clinic.get("enabled")).isEqualTo(false);

        long clinicId = ((Number) clinic.get("id")).longValue();
        assertThat(clinicId).isNotEqualTo(DEFAULT_CLINIC_ID);
        assertThat(count("select count(*) from clinics where slug = ?", SLUG)).isEqualTo(1);
        assertThat(count("select count(*) from users where clinic_id = ?", clinicId)).isEqualTo(1);

        Map<String, Object> admin = ownerJdbc.queryForMap(
                "select role, enabled, clinic_id, full_name from users where email = ?", ADMIN_EMAIL);
        assertThat(admin.get("role")).isEqualTo("ADMIN");
        assertThat(admin.get("enabled")).isEqualTo(true);
        assertThat(admin.get("full_name")).isEqualTo(ADMIN_NAME);
        assertThat(((Number) admin.get("clinic_id")).longValue()).isEqualTo(clinicId);
    }

    @Test
    void theEndpointIsReachableWithoutAToken() throws Exception {
        mockMvc.perform(post("/api/clinics/register")
                        .header("X-Forwarded-For", "198.51.100.2")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(SLUG, CLINIC_NAME, ADMIN_EMAIL, ADMIN_NAME, PASSWORD)))
                .andExpect(status().isAccepted());
    }

    @Test
    void theResponseSaysOnlyThatApprovalIsPending() throws Exception {
        String json = register("198.51.100.3", body(SLUG, CLINIC_NAME, ADMIN_EMAIL, ADMIN_NAME, PASSWORD))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("PENDING_APPROVAL"))
                .andExpect(jsonPath("$.message").isNotEmpty())
                .andReturn().getResponse().getContentAsString();

        long clinicId = ownerJdbc.queryForObject("select id from clinics where slug = ?", Long.class, SLUG);
        long adminId = ownerJdbc.queryForObject("select id from users where email = ?", Long.class, ADMIN_EMAIL);
        assertThat(json)
                .doesNotContain(PASSWORD, "token", "\"id\"", String.valueOf(clinicId), String.valueOf(adminId))
                .isEqualTo(jsonMapper.writeValueAsString(ClinicRegistrationResponse.pendingApproval()));
    }

    @Test
    void theAdminsPasswordIsStoredAsABcryptHashNotPlaintext() throws Exception {
        register("198.51.100.4", body(SLUG, CLINIC_NAME, ADMIN_EMAIL, ADMIN_NAME, PASSWORD))
                .andExpect(status().isAccepted());

        String hash = ownerJdbc.queryForObject(
                "select password_hash from users where email = ?", String.class, ADMIN_EMAIL);

        assertThat(hash).isNotEqualTo(PASSWORD).startsWith("$2");
        assertThat(passwordEncoder.matches(PASSWORD, hash)).isTrue();
    }

    @Test
    void registrationWritesAnAuditRowForTheNewClinic() throws Exception {
        register("198.51.100.5", body(SLUG, CLINIC_NAME, ADMIN_EMAIL, ADMIN_NAME, PASSWORD))
                .andExpect(status().isAccepted());

        long clinicId = ownerJdbc.queryForObject("select id from clinics where slug = ?", Long.class, SLUG);
        Map<String, Object> audit = ownerJdbc.queryForMap(
                "select action, entity_type, entity_id, performed_by, clinic_id, details from audit_logs");

        assertThat(audit.get("action")).isEqualTo("CREATE");
        assertThat(audit.get("entity_type")).isEqualTo("CLINIC");
        assertThat(((Number) audit.get("entity_id")).longValue()).isEqualTo(clinicId);
        assertThat(((Number) audit.get("clinic_id")).longValue()).isEqualTo(clinicId);
        assertThat(audit.get("performed_by")).isEqualTo(ADMIN_EMAIL);
        assertThat((String) audit.get("details")).contains("SELF_REGISTRATION", SLUG);
    }

    @Test
    void theNewAdminCannotLogInWhileTheClinicIsDisabled() throws Exception {
        register("198.51.100.6", body(SLUG, CLINIC_NAME, ADMIN_EMAIL, ADMIN_NAME, PASSWORD))
                .andExpect(status().isAccepted());

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody(ADMIN_EMAIL, PASSWORD)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Invalid email or password"));
    }

    @Test
    void onceApprovedTheSameAdminCanLogInAndTheTokenCarriesTheNewClinicId() throws Exception {
        register("198.51.100.7", body(SLUG, CLINIC_NAME, ADMIN_EMAIL, ADMIN_NAME, PASSWORD))
                .andExpect(status().isAccepted());
        long clinicId = approve(SLUG);

        Claims claims = jwtService.parse(login(ADMIN_EMAIL, PASSWORD)).orElseThrow();

        assertThat(claims.getSubject()).isEqualTo(ADMIN_EMAIL);
        assertThat(claims.get("role")).isEqualTo("ADMIN");
        assertThat(claims.get(JwtService.CLINIC_ID_CLAIM, Number.class).longValue()).isEqualTo(clinicId);
    }

    @Test
    void theApprovedClinicStartsEmptyAndNeverSeesTheDefaultClinicsPatients() throws Exception {
        long otherPatientId = patientInDefaultClinic();
        register("198.51.100.8", body(SLUG, CLINIC_NAME, ADMIN_EMAIL, ADMIN_NAME, PASSWORD))
                .andExpect(status().isAccepted());
        approve(SLUG);
        String token = login(ADMIN_EMAIL, PASSWORD);

        mockMvc.perform(get("/api/patients").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0))
                .andExpect(jsonPath("$.content.length()").value(0));

        mockMvc.perform(get("/api/patients/" + otherPatientId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isNotFound());
    }

    @Test
    void anAlreadyIssuedTokenStopsWorkingWhenTheClinicIsDisabledAgain() throws Exception {
        register("198.51.100.9", body(SLUG, CLINIC_NAME, ADMIN_EMAIL, ADMIN_NAME, PASSWORD))
                .andExpect(status().isAccepted());
        approve(SLUG);
        String token = login(ADMIN_EMAIL, PASSWORD);

        mockMvc.perform(get("/api/patients").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk());

        ownerJdbc.update("update clinics set enabled = false where slug = ?", SLUG);

        mockMvc.perform(get("/api/patients").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void aDuplicateSlugIsRejectedAndWritesNothing() throws Exception {
        register("198.51.100.10", body(SLUG, CLINIC_NAME, ADMIN_EMAIL, ADMIN_NAME, PASSWORD))
                .andExpect(status().isAccepted());
        long clinics = count("select count(*) from clinics");
        long users = count("select count(*) from users");

        register("198.51.100.10", body(SLUG, "Another Clinic", "someone.else@sunrise.test", "Dr Iyer", PASSWORD))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("That clinic address is already taken"));

        assertThat(count("select count(*) from clinics")).isEqualTo(clinics);
        assertThat(count("select count(*) from users")).isEqualTo(users);
        assertThat(count("select count(*) from users where email = ?", "someone.else@sunrise.test")).isZero();
    }

    @Test
    void aDuplicateEmailInTheSameClinicIsRejectedAndWritesNothing() throws Exception {
        register("198.51.100.11", body(SLUG, CLINIC_NAME, ADMIN_EMAIL, ADMIN_NAME, PASSWORD))
                .andExpect(status().isAccepted());
        approve(SLUG);
        long clinics = count("select count(*) from clinics");
        long users = count("select count(*) from users");

        register("198.51.100.11", body("moonrise", "Moonrise Clinic", ADMIN_EMAIL, "Dr Iyer", PASSWORD))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("A user with this email already exists"));

        assertThat(count("select count(*) from clinics")).isEqualTo(clinics);
        assertThat(count("select count(*) from users")).isEqualTo(users);
        assertThat(count("select count(*) from clinics where slug = ?", "moonrise")).isZero();
    }

    @Test
    void aDuplicateEmailInAnotherClinicIsRejectedAndWritesNothing() throws Exception {
        ownerJdbc.update("""
                insert into users (email, password_hash, full_name, role, enabled, clinic_id)
                values (?, ?, 'Default Admin', 'ADMIN', true, ?)""",
                ADMIN_EMAIL, passwordEncoder.encode(PASSWORD), DEFAULT_CLINIC_ID);
        long clinics = count("select count(*) from clinics");
        long users = count("select count(*) from users");

        register("198.51.100.12", body(SLUG, CLINIC_NAME, ADMIN_EMAIL, ADMIN_NAME, PASSWORD))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("A user with this email already exists"));

        assertThat(count("select count(*) from clinics")).isEqualTo(clinics);
        assertThat(count("select count(*) from users")).isEqualTo(users);
        assertThat(count("select count(*) from clinics where slug = ?", SLUG)).isZero();
    }

    @Test
    void aSlugThatCouldNotBeAHostnameIsRejectedAndWritesNothing() throws Exception {
        long clinics = count("select count(*) from clinics");

        for (String bad : new String[] {"Sunrise", "sunrise clinic", "sunrise_clinic", "-sunrise", "sunrise-",
                "sun--rise", "sunrise.clinic", "sunrise/clinic", "ab", "x".repeat(64)}) {
            register("198.51.100.13", body(bad, CLINIC_NAME, ADMIN_EMAIL, ADMIN_NAME, PASSWORD))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.status").value(400));
        }

        assertThat(count("select count(*) from clinics")).isEqualTo(clinics);
        assertThat(count("select count(*) from users")).isZero();
    }

    @Test
    void aReservedSlugIsRejectedAndWritesNothing() throws Exception {
        long clinics = count("select count(*) from clinics");

        for (String reserved : new String[] {"www", "api", "admin", "app", "default"}) {
            register("198.51.100.14", body(reserved, CLINIC_NAME, ADMIN_EMAIL, ADMIN_NAME, PASSWORD))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value("Clinic address '" + reserved + "' is reserved. "
                            + "Choose another."));
        }

        assertThat(count("select count(*) from clinics")).isEqualTo(clinics);
        assertThat(count("select count(*) from users")).isZero();
    }

    @Test
    void tooManyRegistrationsFromOneCallerAreRefusedAsAnApiError() throws Exception {
        for (int i = 0; i < 5; i++) {
            register("198.51.100.15", body("www", CLINIC_NAME, ADMIN_EMAIL, ADMIN_NAME, PASSWORD))
                    .andExpect(status().isBadRequest());
        }

        register("198.51.100.15", body(SLUG, CLINIC_NAME, ADMIN_EMAIL, ADMIN_NAME, PASSWORD))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.status").value(429))
                .andExpect(jsonPath("$.error").value("Too Many Requests"))
                .andExpect(jsonPath("$.message").value("Too many clinic registrations. Try again later."))
                .andExpect(jsonPath("$.requestId").exists());

        assertThat(count("select count(*) from clinics where slug = ?", SLUG)).isZero();

        register("198.51.100.16", body(SLUG, CLINIC_NAME, ADMIN_EMAIL, ADMIN_NAME, PASSWORD))
                .andExpect(status().isAccepted());
    }

    @Test
    void nothingElseUnderApiClinicsIsPublic() throws Exception {
        mockMvc.perform(get("/api/clinics"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/clinics/register"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/clinics")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(SLUG, CLINIC_NAME, ADMIN_EMAIL, ADMIN_NAME, PASSWORD)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void theOpsPathCreatesTheSameDisabledClinicAsTheEndpoint() {
        ProvisionedClinic created = provisioningService.provision(
                new NewClinic(SLUG, CLINIC_NAME, ADMIN_EMAIL, ADMIN_NAME, PASSWORD),
                ClinicProvisioningSource.OPS_SCRIPT);

        assertThat(ownerJdbc.queryForObject("select enabled from clinics where id = ?",
                Boolean.class, created.clinicId())).isFalse();
        assertThat(ownerJdbc.queryForObject("select details from audit_logs where entity_id = ?",
                String.class, created.clinicId())).contains("OPS_SCRIPT");
    }

    private ResultActions register(String caller, String json) throws Exception {
        return mockMvc.perform(post("/api/clinics/register")
                .header("X-Forwarded-For", caller)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json));
    }

    private long approve(String slug) {
        ownerJdbc.update("update clinics set enabled = true where slug = ?", slug);
        return ownerJdbc.queryForObject("select id from clinics where slug = ?", Long.class, slug);
    }

    private long patientInDefaultClinic() {
        return ownerJdbc.queryForObject("""
                insert into patients (first_name, last_name, email, clinic_id)
                values ('Meera', 'Nair', 'meera@default.test', ?)
                returning id""", Long.class, DEFAULT_CLINIC_ID);
    }

    private long count(String sql, Object... args) {
        Long value = ownerJdbc.queryForObject(sql, Long.class, args);
        return value == null ? 0 : value;
    }

    private String login(String email, String password) throws Exception {
        String body = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody(email, password)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return body.replaceAll(".*\"token\"\\s*:\\s*\"([^\"]+)\".*", "$1");
    }

    private static String body(String slug, String name, String email, String adminName, String password) {
        return """
                {"slug":"%s","clinicName":"%s","adminEmail":"%s","adminName":"%s","adminPassword":"%s"}"""
                .formatted(slug, name, email, adminName, password);
    }

    private static String loginBody(String email, String password) {
        return "{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}";
    }
}
