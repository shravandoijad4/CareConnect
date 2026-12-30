package com.careconnet.appointment_service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import com.careconnet.appointment_service.client.DoctorClient;
import com.careconnet.appointment_service.client.PatientClient;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class AppointmentServiceApplicationTests {

    @MockitoBean
    PatientClient patientClient;

    @MockitoBean
    DoctorClient doctorClient;

    @Autowired
    JdbcTemplate jdbc;

    @Test
    void contextLoads() {
    }

    @Test
    void flywayCreatedAppointmentsTable() {
        Integer tables = jdbc.queryForObject("""
                select count(*) from information_schema.tables
                where table_schema = 'public' and table_name = 'appointments'
                """, Integer.class);
        assertThat(tables).isEqualTo(1);
    }

    /** V4 took the DEFAULT 1 off clinic_id, so a booking that forgets the clinic now fails. */
    @Test
    void noTenantColumnStillFallsBackToClinicOne() {
        List<String> withDefault = jdbc.queryForList("""
                select table_name from information_schema.columns
                where table_schema = 'public' and column_name = 'clinic_id' and column_default is not null
                """, String.class);
        assertThat(withDefault).isEmpty();
    }
}
