package com.banking.paymentservice.Repository;

import org.springframework.data.jpa.repository.JpaRepository;

import com.banking.paymentservice.entity.Payment;

public interface PaymentRepository extends JpaRepository<Payment,String>{

}
