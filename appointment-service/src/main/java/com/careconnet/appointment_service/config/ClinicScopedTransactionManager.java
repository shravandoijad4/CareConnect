package com.careconnet.appointment_service.config;

import java.sql.Statement;

import org.hibernate.Session;
import org.springframework.orm.jpa.EntityManagerHolder;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import com.careconnet.appointment_service.security.ClinicContext;

import jakarta.persistence.EntityManagerFactory;

/**
 * Applies the caller's clinic to the database session as soon as a transaction starts, so the
 * row-level security policy V5 created has a value to compare against.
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
