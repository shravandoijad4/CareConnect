package com.careconnet.appointment_service.clinic;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.postgresql.PostgreSQLContainer;

import com.careconnet.appointment_service.TestcontainersConfiguration;
import com.careconnet.appointment_service.client.DoctorClient;
import com.careconnet.appointment_service.client.PatientClient;
import com.careconnet.appointment_service.security.ClinicContext;
import com.careconnet.appointment_service.support.TestDatabase;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

/**
 * Stage 5b: proof that the DATABASE, not the Java code, is refusing another clinic's appointments.
 *
 * Everything here that claims to prove isolation runs raw SQL over a connection owned by the
 * test as the application role - no repository, no Specification, no service. The pool is held
 * to one connection so the "setting does not leak" test really does reuse one physical session.
 */
@SpringBootTest(properties = "spring.datasource.hikari.maximum-pool-size=1")
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class RowLevelSecurityIntegrationTest {

    private static final long CLINIC_ONE = 1L;
    private static final long CLINIC_TWO = 2L;

    private static final LocalDateTime WHEN = LocalDateTime.of(2030, 1, 1, 9, 0);

    @MockitoBean PatientClient patientClient;
    @MockitoBean DoctorClient doctorClient;

    @Autowired PostgreSQLContainer postgres;
    @Autowired TransactionTemplate tx;

    @PersistenceContext EntityManager entityManager;

    private static JdbcTemplate ownerJdbc;
    private static DataSource appDataSource;

    @BeforeEach
    void seed() {
        if (ownerJdbc == null) {
            ownerJdbc = TestDatabase.ownerJdbc(postgres);
            appDataSource = TestDatabase.appDataSource(postgres);
        }
        TestDatabase.truncateAppointments(ownerJdbc);

        insert(CLINIC_ONE, "Asha One", 0);
        insert(CLINIC_ONE, "Bimal One", 1);
        insert(CLINIC_TWO, "Chitra Two", 2);
        insert(CLINIC_TWO, "Deepa Two", 3);
        insert(CLINIC_TWO, "Esha Two", 4);
    }

    // ------------------------------------------------- the database is doing the filtering

    @Test
    void aRawSelectAsTheAppRoleSeesOnlyTheClinicInTheSessionSetting() throws SQLException {
        assertThat(rawPatientNames(CLINIC_ONE)).containsExactlyInAnyOrder("Asha One", "Bimal One");
        assertThat(rawPatientNames(CLINIC_TWO))
                .containsExactlyInAnyOrder("Chitra Two", "Deepa Two", "Esha Two");
    }

    @Test
    void aRawSelectWithNoClinicSettingReturnsNothingRatherThanEverything() throws SQLException {
        assertThat(rawPatientNames(null)).isEmpty();

        try (Connection connection = appDataSource.getConnection();
             Statement statement = connection.createStatement()) {
            assertThat(countOf(statement, "select count(*) from appointments")).isZero();
        }
        assertThat(ownerJdbc.queryForObject("select count(*) from appointments", Integer.class)).isEqualTo(5);
    }

    @Test
    void anInsertIntoAnotherClinicIsRejectedByTheDatabase() {
        assertThatThrownBy(() -> {
            try (Connection connection = appDataSource.getConnection()) {
                connection.setAutoCommit(false);
                try (Statement statement = connection.createStatement()) {
                    statement.execute("SET LOCAL app.clinic_id = '" + CLINIC_ONE + "'");
                    statement.execute("""
                            insert into appointments (clinic_id, patient_id, doctor_id, patient_name,
                                                      doctor_name, appointment_date_time, status)
                            values (%d, 99, 99, 'Smuggled', 'Row', timestamp '2030-06-01 09:00', 'SCHEDULED')
                            """.formatted(CLINIC_TWO));
                }
                connection.commit();
            }
        })
                .isInstanceOf(SQLException.class)
                .hasMessageContaining("row-level security policy");

        assertThat(ownerJdbc.queryForObject(
                "select count(*) from appointments where patient_name = ?", Integer.class, "Smuggled"))
                .isZero();
    }

    @Test
    void anUpdateCannotMoveARowOutOfTheCallersClinic() throws SQLException {
        try (Connection connection = appDataSource.getConnection()) {
            connection.setAutoCommit(false);
            try (Statement statement = connection.createStatement()) {
                statement.execute("SET LOCAL app.clinic_id = '" + CLINIC_ONE + "'");
                assertThatThrownBy(() -> statement.executeUpdate(
                        "update appointments set clinic_id = " + CLINIC_TWO
                                + " where patient_name = 'Asha One'"))
                        .isInstanceOf(SQLException.class)
                        .hasMessageContaining("row-level security policy");
            }
            connection.rollback();
        }

        assertThat(ownerJdbc.queryForObject(
                "select clinic_id from appointments where patient_name = ?", Long.class, "Asha One"))
                .isEqualTo(CLINIC_ONE);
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
    void theAppointmentsTableHasRowLevelSecurityEnabledAndForced() {
        Map<String, Object> flags = ownerJdbc.queryForMap(
                "select relrowsecurity, relforcerowsecurity from pg_class where relname = ?", "appointments");

        assertThat(flags.get("relrowsecurity")).isEqualTo(true);
        assertThat(flags.get("relforcerowsecurity")).isEqualTo(true);
    }

    // ------------------------------------------------- the setting is per transaction

    @Test
    void theClinicSettingDoesNotLeakFromOneTransactionToTheNext() {
        assertThat(countInTransactionFor(CLINIC_ONE)).isEqualTo(2);
        assertThat(countInTransactionFor(CLINIC_TWO)).isEqualTo(3);
        assertThat(countInTransactionFor(CLINIC_ONE)).isEqualTo(2);

        assertThat(countAppointmentsInCurrentTransaction()).isZero();
    }

    // -------------------------------------------------------------------------- helpers

    private int countInTransactionFor(long clinicId) {
        return ClinicContext.callInClinic(clinicId, this::countAppointmentsInCurrentTransaction);
    }

    private int countAppointmentsInCurrentTransaction() {
        Integer count = tx.execute(s -> ((Number) entityManager
                .createNativeQuery("select count(*) from appointments")
                .getSingleResult()).intValue());
        return count == null ? -1 : count;
    }

    private List<String> rawPatientNames(Long clinicId) throws SQLException {
        List<String> names = new ArrayList<>();
        try (Connection connection = appDataSource.getConnection()) {
            connection.setAutoCommit(false);
            try (Statement statement = connection.createStatement()) {
                if (clinicId != null) {
                    statement.execute("SET LOCAL app.clinic_id = '" + clinicId + "'");
                }
                try (ResultSet rs = statement.executeQuery("select patient_name from appointments")) {
                    while (rs.next()) {
                        names.add(rs.getString(1));
                    }
                }
            }
            connection.commit();
        }
        return names;
    }

    private static int countOf(Statement statement, String sql) throws SQLException {
        try (ResultSet rs = statement.executeQuery(sql)) {
            rs.next();
            return rs.getInt(1);
        }
    }

    private void insert(long clinicId, String patientName, int dayOffset) {
        ownerJdbc.update("""
                insert into appointments (clinic_id, patient_id, doctor_id, patient_name,
                                          doctor_name, appointment_date_time, status)
                values (?, ?, ?, ?, ?, ?, 'SCHEDULED')
                """, clinicId, 10L + dayOffset, 7L, patientName, "Dr. Seed",
                WHEN.plusDays(dayOffset));
    }
}
