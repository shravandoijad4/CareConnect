package com.careconnect.patient_service.clinic;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import com.careconnect.patient_service.auth.Role;
import com.careconnect.patient_service.auth.User;
import com.careconnect.patient_service.auth.UserRepository;
import com.careconnect.patient_service.support.TestAuth;
import com.careconnect.patient_service.support.TestDatabase;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

/**
 * Stage 5a: proof that the DATABASE, not the Java code, is refusing another clinic's rows.
 *
 * Everything here that claims to prove isolation runs raw SQL over a connection owned by the
 * test as the application role - no repository, no Specification, no service. The pool is held
 * to one connection so the "setting does not leak" test really does reuse one physical session.
 */
@SpringBootTest(properties = {
        "app.admin.email=",
        "app.admin.password=",
        "spring.datasource.hikari.maximum-pool-size=1"
})
@AutoConfigureMockMvc
@Testcontainers
@ActiveProfiles("test")
class RowLevelSecurityIntegrationTest {

    @Container
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        TestDatabase.register(registry, postgres);
    }

    private static final String LOGIN_EMAIL = "rls.admin@one.test";
    private static final String LOGIN_PASSWORD = "rls-admin-password";

    @Autowired MockMvc mockMvc;
    @Autowired UserRepository userRepository;
    @Autowired ClinicRepository clinicRepository;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired TransactionTemplate tx;

    @PersistenceContext EntityManager entityManager;

    private static JdbcTemplate ownerJdbc;
    private static DataSource appDataSource;

    private Long clinicOne;
    private Long clinicTwo;

    @BeforeEach
    void seed() {
        TestAuth.clear();
        if (ownerJdbc == null) {
            ownerJdbc = TestDatabase.ownerJdbc(postgres);
            appDataSource = TestDatabase.appDataSource(postgres);
        }
        TestDatabase.truncateTenantTables(ownerJdbc);
        ownerJdbc.update("delete from clinics where slug <> ?", Clinic.DEFAULT_SLUG);
        ownerJdbc.update("insert into clinics (name, slug, enabled, created_at) values (?, ?, true, now())",
                "Sunrise Clinic", "sunrise");

        clinicOne = clinicRepository.findBySlug(Clinic.DEFAULT_SLUG).orElseThrow().getId();
        clinicTwo = clinicRepository.findBySlug("sunrise").orElseThrow().getId();

        insertPatient(clinicOne, "One", "Alpha", "one1@patient.test");
        insertPatient(clinicOne, "One", "Beta", "one2@patient.test");
        insertPatient(clinicTwo, "Two", "Gamma", "two1@patient.test");
        insertPatient(clinicTwo, "Two", "Delta", "two2@patient.test");
        insertPatient(clinicTwo, "Two", "Epsilon", "two3@patient.test");

        Long doctorUserId = ownerJdbc.queryForObject("""
                insert into users (email, password_hash, full_name, role, clinic_id)
                values ('seeded.doctor@one.test', 'x', 'Seeded Doctor', 'DOCTOR', ?)
                returning id
                """, Long.class, clinicOne);
        ownerJdbc.update("""
                insert into doctor_profiles (user_id, specialization, license_number, clinic_id)
                values (?, 'Cardiology', 'LIC-SEED', ?)
                """, doctorUserId, clinicOne);
        ownerJdbc.update("""
                insert into audit_logs (action, entity_type, entity_id, performed_by, clinic_id)
                values ('VIEW', 'PATIENT', 1, 'seeded', ?)
                """, clinicOne);
    }

    // ------------------------------------------------- the database is doing the filtering

    @Test
    void aRawSelectAsTheAppRoleSeesOnlyTheClinicInTheSessionSetting() throws SQLException {
        assertThat(rawEmails(clinicOne))
                .containsExactlyInAnyOrder("one1@patient.test", "one2@patient.test");
        assertThat(rawEmails(clinicTwo))
                .containsExactlyInAnyOrder("two1@patient.test", "two2@patient.test", "two3@patient.test");
    }

    @Test
    void aRawSelectWithNoClinicSettingReturnsNothingRatherThanEverything() throws SQLException {
        assertThat(rawEmails(null)).isEmpty();

        try (Connection connection = appDataSource.getConnection();
             Statement statement = connection.createStatement()) {
            assertThat(countOf(statement, "select count(*) from patients")).isZero();
            assertThat(countOf(statement, "select count(*) from audit_logs")).isZero();
            assertThat(countOf(statement, "select count(*) from doctor_profiles")).isZero();
            // users is the one deliberate exception: login looks a user up by their globally
            // unique email before any clinic is known, and JwtAuthFilter does the same.
            assertThat(countOf(statement, "select count(*) from users")).isEqualTo(1);
        }
        assertThat(ownerJdbc.queryForObject("select count(*) from patients", Integer.class)).isEqualTo(5);
        assertThat(ownerJdbc.queryForObject("select count(*) from audit_logs", Integer.class)).isEqualTo(1);
        assertThat(ownerJdbc.queryForObject("select count(*) from doctor_profiles", Integer.class)).isEqualTo(1);
    }

    @Test
    void anInsertIntoAnotherClinicIsRejectedByTheDatabase() {
        assertThatThrownBy(() -> {
            try (Connection connection = appDataSource.getConnection()) {
                connection.setAutoCommit(false);
                try (Statement statement = connection.createStatement()) {
                    statement.execute("SET LOCAL app.clinic_id = '" + clinicOne + "'");
                    statement.execute("""
                            insert into patients (first_name, last_name, email, clinic_id)
                            values ('Smuggled', 'Row', 'smuggled@patient.test', %d)
                            """.formatted(clinicTwo));
                }
                connection.commit();
            }
        })
                .isInstanceOf(SQLException.class)
                .hasMessageContaining("row-level security policy");

        assertThat(ownerJdbc.queryForObject(
                "select count(*) from patients where email = ?", Integer.class, "smuggled@patient.test"))
                .isZero();
    }

    @Test
    void anUpdateCannotMoveARowOutOfTheCallersClinic() throws SQLException {
        try (Connection connection = appDataSource.getConnection()) {
            connection.setAutoCommit(false);
            try (Statement statement = connection.createStatement()) {
                statement.execute("SET LOCAL app.clinic_id = '" + clinicOne + "'");
                assertThatThrownBy(() -> statement.executeUpdate(
                        "update patients set clinic_id = " + clinicTwo + " where email = 'one1@patient.test'"))
                        .isInstanceOf(SQLException.class)
                        .hasMessageContaining("row-level security policy");
            }
            connection.rollback();
        }

        assertThat(ownerJdbc.queryForObject(
                "select clinic_id from patients where email = ?", Long.class, "one1@patient.test"))
                .isEqualTo(clinicOne);
    }

    // ------------------------------------------------- the role cannot opt out of the policies

    @Test
    void theApplicationRoleIsNeitherASuperuserNorAllowedToBypassRowLevelSecurity() {
        Map<String, Object> role = ownerJdbc.queryForMap(
                "select rolsuper, rolbypassrls, rolcanlogin from pg_roles where rolname = ?",
                TestDatabase.APP_USER);

        assertThat(role.get("rolsuper")).isEqualTo(false);
        assertThat(role.get("rolbypassrls")).isEqualTo(false);
        assertThat(role.get("rolcanlogin")).isEqualTo(true);
    }

    @Test
    void theApplicationReallyConnectsAsThatRole() throws SQLException {
        try (Connection connection = appDataSource.getConnection();
             Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("select current_user")) {
            rs.next();
            assertThat(rs.getString(1)).isEqualTo(TestDatabase.APP_USER);
        }
        String throughTheApplicationPool = (String) tx.execute(s -> entityManager
                .createNativeQuery("select current_user")
                .getSingleResult());
        assertThat(throughTheApplicationPool).isEqualTo(TestDatabase.APP_USER);
    }

    @Test
    void everyTenantTableHasRowLevelSecurityEnabledAndForced() {
        for (String table : List.of("patients", "audit_logs", "doctor_profiles", "users")) {
            Map<String, Object> flags = ownerJdbc.queryForMap(
                    "select relrowsecurity, relforcerowsecurity from pg_class where relname = ?", table);
            assertThat(flags.get("relrowsecurity")).as("%s row level security", table).isEqualTo(true);
            assertThat(flags.get("relforcerowsecurity")).as("%s forced", table).isEqualTo(true);
        }
    }

    // ------------------------------------------------- the setting is per transaction

    @Test
    void theClinicSettingDoesNotLeakFromOneTransactionToTheNext() {
        assertThat(patientCountInTransactionFor(clinicOne)).isEqualTo(2);
        assertThat(patientCountInTransactionFor(clinicTwo)).isEqualTo(3);
        assertThat(patientCountInTransactionFor(clinicOne)).isEqualTo(2);

        int withNoClinicAtAll = countPatientsInCurrentTransaction();
        assertThat(withNoClinicAtAll).isZero();
    }

    // ------------------------------------------------- login still works

    @Test
    void loginStillWorksEvenThoughNoClinicIsKnownYet() throws Exception {
        ClinicContext.runInClinic(clinicOne, () -> userRepository.save(User.builder()
                .email(LOGIN_EMAIL)
                .passwordHash(passwordEncoder.encode(LOGIN_PASSWORD))
                .fullName("RLS Admin")
                .role(Role.ADMIN)
                .enabled(true)
                .clinic(clinicRepository.getReferenceById(clinicOne))
                .build()));

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + LOGIN_EMAIL + "\",\"password\":\"" + LOGIN_PASSWORD + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").isNotEmpty());
    }

    // -------------------------------------------------------------------------- helpers

    private int patientCountInTransactionFor(Long clinicId) {
        return ClinicContext.callInClinic(clinicId, this::countPatientsInCurrentTransaction);
    }

    private int countPatientsInCurrentTransaction() {
        Integer count = tx.execute(s -> ((Number) entityManager
                .createNativeQuery("select count(*) from patients")
                .getSingleResult()).intValue());
        return count == null ? -1 : count;
    }

    private List<String> rawEmails(Long clinicId) throws SQLException {
        List<String> emails = new ArrayList<>();
        try (Connection connection = appDataSource.getConnection()) {
            connection.setAutoCommit(false);
            try (Statement statement = connection.createStatement()) {
                if (clinicId != null) {
                    statement.execute("SET LOCAL app.clinic_id = '" + clinicId + "'");
                }
                try (ResultSet rs = statement.executeQuery("select email from patients")) {
                    while (rs.next()) {
                        emails.add(rs.getString(1));
                    }
                }
            }
            connection.commit();
        }
        return emails;
    }

    private static int countOf(Statement statement, String sql) throws SQLException {
        try (ResultSet rs = statement.executeQuery(sql)) {
            rs.next();
            return rs.getInt(1);
        }
    }

    private void insertPatient(Long clinicId, String first, String last, String email) {
        ownerJdbc.update("""
                insert into patients (first_name, last_name, email, clinic_id)
                values (?, ?, ?, ?)
                """, first, last, email, clinicId);
    }
}
