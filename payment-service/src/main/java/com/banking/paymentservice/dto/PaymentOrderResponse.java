package com.banking.paymentservice.dto;

import java.math.BigDecimal;

import com.banking.paymentservice.entity.PaymentStatus;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;


@Data
@NoArgsConstructor
@AllArgsConstructor
public class PaymentOrderResponse {
	
	
private String paymentId;

private String razorPayOrderId;

private BigDecimal amount;

private String currency;

//instead of enum we are going to store it as a String value
private String status;

private String razorPayKeyId;

}
