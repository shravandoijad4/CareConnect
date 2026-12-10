package com.careconnect.patient_service.model;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;

@Entity

public class Doctor {
    @Id
    private int id;
}
