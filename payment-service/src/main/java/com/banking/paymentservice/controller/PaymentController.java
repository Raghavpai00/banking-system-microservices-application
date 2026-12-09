package com.banking.paymentservice.controller;

import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.banking.paymentservice.dto.CreatePaymentRequest;
import com.banking.paymentservice.dto.PaymentOrderResponse;
import com.banking.paymentservice.service.PaymentService;
import com.razorpay.RazorpayException;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@RestController
@RequestMapping("api/v1/payments")
@Slf4j
@RequiredArgsConstructor
public class PaymentController {

	private final PaymentService paymentService;
	
	//create order
	//when user click on send money it create order
	//next is webhook - webhooks inbuilt with the events . 
	//once the status is changed webhook captured the event and then update the backend
	// "a webhook is an event-driven HTTP callback,
	//where a source server automatically sends a http post request with a json payload to a target url,
	//whenever specific event occurs"
	
	@PostMapping("/create-order")
	public ResponseEntity<PaymentOrderResponse> createPaymentOrder(
			@Valid @RequestBody CreatePaymentRequest request) throws RazorpayException{
		
		return ResponseEntity.status(HttpStatus.CREATED )
				.body(paymentService.createPaymentOrder(request));
	}
	
	//important
	
	//Razorpay webhook endpoint
	@PostMapping("/webhook")
	public ResponseEntity<String>handleWebHook(
			@RequestBody Map<String, Object> payload){
		 paymentService.handleWebHook(payload);
		 return ResponseEntity.ok("Webhook processed");
	}
	
}
