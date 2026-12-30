package com.careconnect.patient_service.config;

import java.sql.Statement;

import org.hibernate.Session;
import org.springframework.orm.jpa.EntityManagerHolder;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import com.careconnect.patient_service.clinic.ClinicContext;

import jakarta.persistence.EntityManagerFactory;

/**
 * Applies the caller's clinic to the database session as soon as a transaction starts, so the
 * row-level security policies V11 created have a value to compare against.
 */
public class ClinicScopedTransactionManager extends JpaTransactionManager {

    public ClinicScopedTransactionManager(EntityManagerFactory entityManagerFactory) {
        super(entityManagerFactory);
    }

    @Override
    protected void doBegin(Object transaction, TransactionDefinition definition) {
        super.doBegin(transaction, definition);

        Long clinicId = ClinicContext.currentClinicId();
        EntityManagerFactory factory = getEntityManagerFactory();
        if (clinicId == null || factory == null) {
            return;
        }
        if (!(TransactionSynchronizationManager.getResource(factory) instanceof EntityManagerHolder holder)) {
            return;
        }

        String statement = "SET LOCAL app.clinic_id = '" + clinicId.longValue() + "'";
        holder.getEntityManager().unwrap(Session.class).doWork(connection -> {
            try (Statement jdbcStatement = connection.createStatement()) {
                jdbcStatement.execute(statement);
            }
        });
    }
}
