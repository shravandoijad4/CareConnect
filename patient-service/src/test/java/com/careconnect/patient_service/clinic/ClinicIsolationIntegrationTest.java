package com.careconnect.patient_service.clinic;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import com.careconnect.patient_service.auth.Role;
import com.careconnect.patient_service.auth.User;
import com.careconnect.patient_service.auth.UserRepository;
import com.careconnect.patient_service.doctor.DoctorProfile;
import com.careconnect.patient_service.doctor.DoctorProfileRepository;
import com.careconnect.patient_service.dto.PageResponse;
import com.careconnect.patient_service.dto.PatientResponse;
import com.careconnect.patient_service.dto.PatientStatsResponse;
import com.careconnect.patient_service.model.Patient;
import com.careconnect.patient_service.repository.PatientRepository;
import com.careconnect.patient_service.service.PatientService;
import com.careconnect.patient_service.support.TestAuth;
import com.careconnect.patient_service.support.TestDatabase;

/**
 * Stage 3 of multi-tenancy, and the single most important test in the project: two clinics share
 * every table, and a caller from one must not be able to see, count, reach or change a single row
 * of the other - by list, search, stats, id, update, delete, claim, doctor lookup or audit trail.
 *
 * The admin seeding properties are blanked here so the test owns every row it reasons about, and
 * so this class gets its own Spring context (and therefore its own container) rather than sharing
 * one with another integration test.
 */
@SpringBootTest(properties = {"app.admin.email=", "app.admin.password="})
@AutoConfigureMockMvc
@Testcontainers
@ActiveProfiles("test")
class ClinicIsolationIntegrationTest {

    @Container
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        TestDatabase.register(registry, postgres);
    }

    private static final String ADMIN_ONE = "admin@one.test";
    private static final String ADMIN_TWO = "admin@two.test";
    private static final String DOCTOR_ONE = "asha@one.test";
    private static final String DOCTOR_TWO = "bimal@two.test";

    /** The same patient email exists in clinic two; V9 made that legal, so clinic one may still use it. */
    private static final String SHARED_EMAIL = "shared@patient.test";

    private static final int ONE_ASSIGNED = 3;
    private static final int ONE_UNASSIGNED = 2;
    private static final int ONE_TOTAL = ONE_ASSIGNED + ONE_UNASSIGNED;
    private static final int TWO_ASSIGNED = 4;
    private static final int TWO_UNASSIGNED = 2;
    private static final int TWO_TOTAL = TWO_ASSIGNED + TWO_UNASSIGNED;

    @Autowired MockMvc mockMvc;
    @Autowired PatientService patientService;
    @Autowired PatientRepository patientRepository;
    @Autowired DoctorProfileRepository doctorProfileRepository;
    @Autowired UserRepository userRepository;
    @Autowired ClinicRepository clinicRepository;
    @Autowired TransactionTemplate tx;

    /** The container owner is a superuser, so it sees every clinic: fixtures and raw probes only. */
    private static JdbcTemplate ownerJdbc;

    private Clinic one;
    private Clinic two;
    private DoctorProfile doctorOne;
    private DoctorProfile doctorTwo;
    private List<Long> clinicOnePatientIds;
    private List<Long> clinicTwoPatientIds;
    private Long clinicTwoAssignedId;
    private Long clinicTwoUnassignedId;

    @BeforeEach
    void seed() {
        TestAuth.clear();
        if (ownerJdbc == null) {
            ownerJdbc = TestDatabase.ownerJdbc(postgres);
        }
        TestDatabase.truncateTenantTables(ownerJdbc);
        ownerJdbc.update("delete from clinics where slug <> ?", Clinic.DEFAULT_SLUG);
        ownerJdbc.update("insert into clinics (name, slug, enabled, created_at) values (?, ?, true, ?)",
                "Sunrise Clinic", "sunrise", LocalDateTime.now());

        one = clinicRepository.findBySlug(Clinic.DEFAULT_SLUG).orElseThrow();
        two = clinicRepository.findBySlug("sunrise").orElseThrow();

        // Every row below is written through the application, so it has to declare its clinic:
        // the V11 policies reject an insert whose clinic_id is not the one in app.clinic_id.
        ClinicContext.runInClinic(one.getId(), this::seedClinicOne);
        ClinicContext.runInClinic(two.getId(), this::seedClinicTwo);

        clinicTwoAssignedId = clinicTwoPatientIds.getFirst();
        clinicTwoUnassignedId = clinicTwoPatientIds.getLast();
    }

    private void seedClinicOne() {
        admin(one, ADMIN_ONE, "Admin One");
        doctorOne = doctor(one, DOCTOR_ONE, "Asha Rao", "LIC-1", "Cardiology");

        clinicOnePatientIds = new ArrayList<>();
        for (int i = 1; i <= ONE_TOTAL; i++) {
            clinicOnePatientIds.add(patient(one, "One" + i, "Alpha" + i,
                    "one" + i + "@patient.test", i <= ONE_ASSIGNED ? doctorOne : null));
        }
    }

    private void seedClinicTwo() {
        admin(two, ADMIN_TWO, "Admin Two");
        // The same licence number in both clinics: legal since V9, and proof the seed itself is per-clinic.
        doctorTwo = doctor(two, DOCTOR_TWO, "Bimal Sen", "LIC-1", "Neurology");

        clinicTwoPatientIds = new ArrayList<>();
        for (int i = 1; i <= TWO_TOTAL; i++) {
            String email = i == 1 ? SHARED_EMAIL : "two" + i + "@patient.test";
            clinicTwoPatientIds.add(patient(two, "Two" + i, "Bravo" + i,
                    email, i <= TWO_ASSIGNED ? doctorTwo : null));
        }
    }

    @AfterEach
    void clearAuthentication() {
        TestAuth.clear();
    }

    // ---------------------------------------------------------------- reads

    @Test
    void pagedListNeverLeaksAnotherClinicsPatientsAtAnyPageSize() {
        for (int size : new int[]{1, 2, 3, 5, 100}) {
            List<Long> seen = new ArrayList<>();
            PageResponse<PatientResponse> first = listAsAdminOne(size, 0);
            assertThat(first.totalElements()).isEqualTo(ONE_TOTAL);
            for (int page = 0; page < first.totalPages(); page++) {
                listAsAdminOne(size, page).content().forEach(p -> seen.add(p.id()));
            }
            assertThat(seen).containsExactlyInAnyOrderElementsOf(clinicOnePatientIds)
                    .doesNotContainAnyElementsOf(clinicTwoPatientIds);
        }
    }

    @Test
    void pagedListNeverLeaksAnotherClinicsPatientsToADoctorEither() {
        TestAuth.set(DOCTOR_ONE, Role.DOCTOR, one.getId());
        PageResponse<PatientResponse> page = patientService.getAll(
                DOCTOR_ONE, false, null, "all", 0, 100, "lastName,asc");

        assertThat(page.totalElements()).isEqualTo(ONE_TOTAL);
        assertThat(page.content().stream().map(PatientResponse::id).toList())
                .doesNotContainAnyElementsOf(clinicTwoPatientIds);
    }

    @Test
    void searchNeverFindsAnotherClinicsPatient() {
        TestAuth.set(ADMIN_ONE, Role.ADMIN, one.getId());
        assertThat(patientService.getAll(ADMIN_ONE, true, "Bravo", "all", 0, 100, "lastName,asc")
                .totalElements()).isZero();
        assertThat(patientService.getAll(ADMIN_ONE, true, SHARED_EMAIL, "all", 0, 100, "lastName,asc")
                .totalElements()).isZero();
        assertThat(patientService.getAll(ADMIN_ONE, true, "Bimal", "all", 0, 100, "lastName,asc")
                .totalElements()).isZero();

        TestAuth.set(ADMIN_TWO, Role.ADMIN, two.getId());
        assertThat(patientService.getAll(ADMIN_TWO, true, "Bravo", "all", 0, 100, "lastName,asc")
                .totalElements()).isEqualTo(TWO_TOTAL);
    }

    @Test
    void statsCountOnlyTheCallersClinic() {
        TestAuth.set(ADMIN_ONE, Role.ADMIN, one.getId());
        assertThat(patientService.stats(ADMIN_ONE, true))
                .isEqualTo(new PatientStatsResponse(ONE_TOTAL, ONE_ASSIGNED, ONE_UNASSIGNED, 0));

        TestAuth.set(DOCTOR_ONE, Role.DOCTOR, one.getId());
        assertThat(patientService.stats(DOCTOR_ONE, false))
                .isEqualTo(new PatientStatsResponse(ONE_TOTAL, ONE_ASSIGNED, ONE_UNASSIGNED, ONE_ASSIGNED));

        TestAuth.set(ADMIN_TWO, Role.ADMIN, two.getId());
        assertThat(patientService.stats(ADMIN_TWO, true))
                .isEqualTo(new PatientStatsResponse(TWO_TOTAL, TWO_ASSIGNED, TWO_UNASSIGNED, 0));
    }

    @Test
    void getByIdOfAnotherClinicsPatientIsNotFoundAndNeverForbidden() throws Exception {
        for (String caller : List.of(ADMIN_ONE, DOCTOR_ONE)) {
            Role role = caller.equals(ADMIN_ONE) ? Role.ADMIN : Role.DOCTOR;
            for (Long id : clinicTwoPatientIds) {
                mockMvc.perform(as(get("/api/patients/" + id), caller, role, one.getId()))
                        .andExpect(status().isNotFound());
            }
        }
    }

    @Test
    void doctorListAndGetByIdNeverCrossTheClinicBoundary() throws Exception {
        mockMvc.perform(as(get("/api/doctors"), ADMIN_ONE, Role.ADMIN, one.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(doctorOne.getId()));

        mockMvc.perform(as(get("/api/doctors/" + doctorTwo.getId()), ADMIN_ONE, Role.ADMIN, one.getId()))
                .andExpect(status().isNotFound());
        mockMvc.perform(as(get("/api/doctors/" + doctorTwo.getId()), DOCTOR_ONE, Role.DOCTOR, one.getId()))
                .andExpect(status().isNotFound());
    }

    @Test
    void auditLogsShowOnlyTheCallersClinic() throws Exception {
        mockMvc.perform(as(get("/api/patients/" + clinicOnePatientIds.getFirst()), ADMIN_ONE, Role.ADMIN, one.getId()))
                .andExpect(status().isOk());
        mockMvc.perform(as(get("/api/patients/" + clinicTwoAssignedId), ADMIN_TWO, Role.ADMIN, two.getId()))
                .andExpect(status().isOk());

        mockMvc.perform(as(get("/api/audit-logs"), ADMIN_ONE, Role.ADMIN, one.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].entityId").value(clinicOnePatientIds.getFirst()));

        mockMvc.perform(as(get("/api/audit-logs")
                                .param("entityType", "PATIENT")
                                .param("entityId", String.valueOf(clinicTwoAssignedId)),
                        ADMIN_ONE, Role.ADMIN, one.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    // --------------------------------------------------------------- writes

    @Test
    void updateOfAnotherClinicsPatientIsNotFoundAndChangesNothing() throws Exception {
        mockMvc.perform(as(put("/api/patients/" + clinicTwoAssignedId), ADMIN_ONE, Role.ADMIN, one.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(patientJson("Hacked", "Hacked", SHARED_EMAIL, null)))
                .andExpect(status().isNotFound());

        assertThat(firstNameOf(clinicTwoAssignedId)).isEqualTo("Two1");
    }

    @Test
    void deleteOfAnotherClinicsPatientIsNotFoundAndLeavesTheRow() throws Exception {
        mockMvc.perform(as(delete("/api/patients/" + clinicTwoAssignedId), ADMIN_ONE, Role.ADMIN, one.getId()))
                .andExpect(status().isNotFound());

        assertThat(ownerJdbc.queryForObject(
                "select count(*) from patients where id = ?", Integer.class, clinicTwoAssignedId)).isEqualTo(1);
    }

    @Test
    void claimOfAnotherClinicsPatientUpdatesZeroRowsAndLeavesItUnassigned() throws Exception {
        TestAuth.set(DOCTOR_ONE, Role.DOCTOR, one.getId());
        int rows = tx.execute(s -> patientRepository.claim(
                clinicTwoUnassignedId, one.getId(), doctorOne, LocalDateTime.now()));
        assertThat(rows).isZero();

        mockMvc.perform(as(post("/api/patients/" + clinicTwoUnassignedId + "/claim"),
                        DOCTOR_ONE, Role.DOCTOR, one.getId()))
                .andExpect(status().isConflict());

        assertThat(doctorIdOf(clinicTwoUnassignedId)).isNull();
    }

    @Test
    void anEmailTakenInAnotherClinicDoesNotBlockCreationHere() throws Exception {
        mockMvc.perform(as(post("/api/patients"), ADMIN_ONE, Role.ADMIN, one.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(patientJson("Shared", "Email", SHARED_EMAIL, null)))
                .andExpect(status().isCreated());

        assertThat(ownerJdbc.queryForObject(
                "select count(*) from patients where email = ?", Integer.class, SHARED_EMAIL)).isEqualTo(2);
    }

    @Test
    void theSameEmailTwiceInsideOneClinicIsStillRejected() throws Exception {
        mockMvc.perform(as(post("/api/patients"), ADMIN_ONE, Role.ADMIN, one.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(patientJson("Dup", "Licate", "one1@patient.test", null)))
                .andExpect(status().isConflict());
    }

    @Test
    void aPatientCreatedByAClinicTwoAdminLandsInClinicTwoWithItsAuditRow() throws Exception {
        mockMvc.perform(as(post("/api/patients"), ADMIN_TWO, Role.ADMIN, two.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(patientJson("Fresh", "Charlie", "fresh@patient.test", null)))
                .andExpect(status().isCreated());

        Long newId = ownerJdbc.queryForObject(
                "select id from patients where email = ?", Long.class, "fresh@patient.test");
        assertThat(clinicIdOf("patients", newId)).isEqualTo(two.getId());
        assertThat(ownerJdbc.queryForObject(
                "select clinic_id from audit_logs where entity_type = 'PATIENT' and entity_id = ?",
                Long.class, newId)).isEqualTo(two.getId());
    }

    @Test
    void creatingADoctorPutsBothTheUserRowAndTheProfileRowInTheCallersClinic() throws Exception {
        mockMvc.perform(as(post("/api/doctors"), ADMIN_TWO, Role.ADMIN, two.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"new.doctor@two.test","password":"password123","fullName":"New Doctor",
                                 "specialization":"Oncology","licenseNumber":"LIC-NEW"}
                                """))
                .andExpect(status().isCreated());

        Long userId = ownerJdbc.queryForObject(
                "select id from users where email = ?", Long.class, "new.doctor@two.test");
        Long profileId = ownerJdbc.queryForObject(
                "select id from doctor_profiles where user_id = ?", Long.class, userId);

        assertThat(clinicIdOf("users", userId)).isEqualTo(two.getId());
        assertThat(clinicIdOf("doctor_profiles", profileId)).isEqualTo(two.getId());
    }

    @Test
    void anAdminCannotAssignAPatientToAnotherClinicsDoctor() throws Exception {
        mockMvc.perform(as(post("/api/patients"), ADMIN_ONE, Role.ADMIN, one.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(patientJson("Cross", "Clinic", "cross@patient.test", doctorTwo.getId())))
                .andExpect(status().isNotFound());

        assertThat(ownerJdbc.queryForObject(
                "select count(*) from patients where email = ?", Integer.class, "cross@patient.test")).isZero();
    }

    // -------------------------------------------------------------- helpers

    private PageResponse<PatientResponse> listAsAdminOne(int size, int page) {
        TestAuth.set(ADMIN_ONE, Role.ADMIN, one.getId());
        return patientService.getAll(ADMIN_ONE, true, null, "all", page, size, "lastName,asc");
    }

    private static MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder builder,
                                                    String email, Role role, Long clinicId) {
        return builder.with(authentication(TestAuth.of(email, role, clinicId)));
    }

    private static String patientJson(String first, String last, String email, Long doctorId) {
        return """
                {"firstName":"%s","lastName":"%s","email":"%s","doctorId":%s}
                """.formatted(first, last, email, doctorId == null ? "null" : doctorId);
    }

    private Long clinicIdOf(String table, Long id) {
        return ownerJdbc.queryForObject("select clinic_id from " + table + " where id = ?", Long.class, id);
    }

    private String firstNameOf(Long id) {
        return ownerJdbc.queryForObject("select first_name from patients where id = ?", String.class, id);
    }

    private Long doctorIdOf(Long id) {
        return ownerJdbc.queryForObject("select doctor_id from patients where id = ?", Long.class, id);
    }

    private void admin(Clinic clinic, String email, String fullName) {
        userRepository.save(User.builder()
                .email(email).passwordHash("x").fullName(fullName)
                .role(Role.ADMIN).enabled(true).clinic(clinic).build());
    }

    private DoctorProfile doctor(Clinic clinic, String email, String fullName, String license, String department) {
        User user = userRepository.save(User.builder()
                .email(email).passwordHash("x").fullName(fullName)
                .role(Role.DOCTOR).enabled(true).clinic(clinic).build());
        return doctorProfileRepository.save(DoctorProfile.builder()
                .user(user).specialization(department).licenseNumber(license)
                .department(department).clinic(clinic).build());
    }

    private Long patient(Clinic clinic, String first, String last, String email, DoctorProfile doctor) {
        return patientRepository.save(Patient.builder()
                .firstName(first).lastName(last).email(email)
                .doctor(doctor).clinic(clinic).build()).getId();
    }
}
