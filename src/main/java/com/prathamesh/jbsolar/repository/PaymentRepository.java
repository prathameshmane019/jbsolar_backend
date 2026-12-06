package com.prathamesh.jbsolar.repository;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.prathamesh.jbsolar.domain.Payment;
import com.prathamesh.jbsolar.domain.PaymentStatus;

import jakarta.persistence.LockModeType;

public interface PaymentRepository extends JpaRepository<Payment, UUID>, JpaSpecificationExecutor<Payment> {
    @Override
    @EntityGraph(attributePaths = {"policy"})
    Page<Payment> findAll(Specification<Payment> spec, Pageable pageable);

    Optional<Payment> findFirstByPolicyIdAndGatewayAndStatusOrderByCreatedAtDesc(
            UUID policyId, String gateway, PaymentStatus status);
    Optional<Payment> findByPaymentNumber(String paymentNumber);
    Optional<Payment> findByMerchantOrderId(String merchantOrderId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Payment p where p.paymentNumber = :paymentNumber")
    Optional<Payment> findByPaymentNumberForUpdate(@Param("paymentNumber") String paymentNumber);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Payment p where p.id = :id")
    Optional<Payment> findByIdForUpdate(@Param("id") UUID id);
}
