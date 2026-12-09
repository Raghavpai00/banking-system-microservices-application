package com.banking.paymentservice.Repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.banking.paymentservice.entity.Payment;

public interface PaymentRepository extends JpaRepository<Payment,String>{

	Optional<Payment>findByRazorPayOrderId(String orderId);
	
}
