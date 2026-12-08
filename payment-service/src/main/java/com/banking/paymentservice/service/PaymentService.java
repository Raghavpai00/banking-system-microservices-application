package com.banking.paymentservice.service;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.banking.paymentservice.Repository.PaymentRepository;
import com.banking.paymentservice.dto.CreatePaymentRequest;
import com.banking.paymentservice.dto.PaymentOrderResponse;
import com.banking.paymentservice.entity.Payment;
import com.banking.paymentservice.entity.PaymentStatus;

import jakarta.persistence.criteria.Order;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Service
@Slf4j
@RequiredArgsConstructor
public class PaymentService {

	private final PaymentRepository paymentRepository;
	
	@Value("$(razorpay.key-id")
	private String keyId;
	
	@Value("$(razorpay.key-secret")
	private String keySecret;
	
	private static final String PAYMENT_COMPLETED_TOPIC="payment.completed";

	private static final String PAYMENT_FAILED_TOPIC="payment.completed";

	/*
	 * Create Razorpay payment order
	 * FLOW
	 * 1. Create Order in Razorpay
	 * 2.Save Payment record in db
	 * 3.Return order details to front end
	 * 4.Frontend show Razorpay checkout
	 * 5.User pays
	 * 6.Razorpay calls webhook
	 * @param request
	 * @return
	 * 
	 * 
	 * */
	
	public PaymentOrderResponse createPaymentOrder
	(CreatePaymentRequest request) throws RazorpayException{
		
		log.info("Creating payment order for account: {} amount: {}",
					request.getAccountNumber(),request.getAmount());
		
			RazorpayClient razorpayClient=new RazorpayClient();
		
			int convertAmount=request.getAmount()
					.multiply(BigDecimal.valueOf(100))
					.intValue();
		
			JSONObject orderRequest=new JSONObject();
			orderRequest.put("amount",convertedAmount);
			orderRequest.put("currency","USD/INR");
			orderRequest.put("receipt","rcpt_"+ System.currentTimeMillis()+UUID.randomUUID().toString()
					.replace("_", "").substring(0,10)
					);
			
			Order razorPayOrder=razorpayClient.orders.create(orderRequest);
	
			log.info("Razorpay order created:{}",razorPayOrder.get("id").toString());
	
			
			//save payment record
			Payment payment=new Payment();
			payment.setRazorPayOrderId(razorPayOrder.get("id").toString());
			payment.setAccountNumber(request.getAccountNumber());
			payment.setAmount(request.getAmount());
			payment.setCurrency("USD/INR");
			payment.setStatus(PaymentStatus.CREATED);
			payment.setDescription(request.getDescription());
	
			Payment savedPayment= paymentRepository.save(payment);
			
			return new PaymentOrderResponse(
					savedPayment.getId(),
					razorPayOrder.get("id").toString(),
					request.getAmount(),
					"USD/INR",
					"CREATED",
					keyId
					); 
			{
				
			}
	}
	
	//for real projects webhook is not mandetory but recomended
	//webhook contains  events (all the payment related events)
	//events like payment failed,paymeent success,order failed,order success,payment cancelled
	// 
	//
	
	public void handleWebHook(Map<String, Object> payload) {
		log.info("Received Razorpay webhook: {}",payload.get("event"));
	
	String event=(String) payload.get("event");
	
	if("payment.captured".equals(event)) {
		handlePaymentSuccess(payload); //need to create method handlePaymentSuccess
	}
	else if("payment.failed".equals(event)) {
		handlePaymentFailure(payload);
	}
	}
	
	private void handlePaymentSuccess(Map<String,Object>payload) {
		try {
			Map<String,Object> paymentData=extractPaymentData(payload);  //extractPaymentData-helper method
			String orderId=paymentData.get("order_id").toString();
			String paymentId=(String)paymentData.get("id");
			
			Payment payment=paymentRepository.findByRazorPayOrderId(orderId)
						.orElseThrow(() -> new RuntimeException("payment not found for order: "+orderId));
			
			payment.setRazorPayPaymentId(paymentId);
			payment.setStatus(PaymentStatus.COMPLETED);
			paymentRepository.save(payment);
		
			
			//publish payment completed event
			Map<String, Object>event=new HashMap<>();
			
		}catch(Exception e) {
			
		}
	}
}
