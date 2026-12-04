package com.banking.transaction_service.service;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Service;

import com.banking.transaction_service.Entity.Transaction;
import com.banking.transaction_service.Entity.TransactionStatus;
import com.banking.transaction_service.Repository.TransactionRepository;

import lombok.AllArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Service
@Slf4j
@AllArgsConstructor
public class TransactionEventConsumer {
	
	private final TransactionRepository transactionRepository;
	private final RedisTemplate<String,String> redisTemplate;
	private final TransactionService transactionService;
	private static final long OTP_EXPIRY_MINUTES=5;
	private final KafkaTemplate<String,Object> kafkaTemplate;
	private static final String TRANSACTION_OTP_GENERATED_TOPIC="transaction.otp.generated";
/*
 * consume verification.required
 * Generate OTP ask user to verify
 * @param payload
 * */
	
	@KafkaListener(topics="verification.required")
	public void consumeVerificationRequired(
			@Payload Map<String,Object> payload) {
	
		try {
			
			String transactionId=(String) payload.get("transactionId");
			String accountNumber=(String) payload.get("accountNumber");
			String reason=(String)payload.get("reason");
			
			log.info("Verification required - transaction: {} reason: {}",transactionId, reason);
			Transaction transaction=transactionRepository.findById(transactionId).orElseThrow(()->new RuntimeException("transaction not found "+transactionId
					));
			
			//idompotency guard
			//Idempotency in a REST API means making the exact same request multiple times produces the same server state as making it once
			if(transaction.getStatus() !=TransactionStatus.PROCESSING) {
				log.warn("Transaction {} not PROCESSING - skipping ",transactionId);
				return;
			}
			
			//generate 6 digit otp
			
			String otp=String.format("%06d", (int)(Math.random()*900000)+100000);
			
			//store otp in redis expires in 5 min
			
			String otpKey="verification:otp"+transactionId;
			redisTemplate.opsForValue().set(otpKey,otp,OTP_EXPIRY_MINUTES,TimeUnit.MINUTES);
			
			//Update Status
			transaction.setStatus(TransactionStatus.PENDING_VERIFACTION);
			transactionRepository.save(transaction);
			
			//notify user
			//once  my bank system generates otp -> user gets otp on his phone via sms or email
			//we publish an event of otp generation ->
			//	notificationService consume it -> 
			//	notification service calls the verify otp method of transactionService
			//
			
			Map<String,Object> otpEvent=new HashMap<>();
			otpEvent.put("transactionId", transactionId);
			otpEvent.put("accountNumber", accountNumber);
			otpEvent.put("reason", reason);
			otpEvent.put("otp", otp);
			otpEvent.put("amount", payload.get("amount"));
			
			
					kafkaTemplate.send(TRANSACTION_OTP_GENERATED_TOPIC,transactionId,otpEvent);
		}
		catch(Exception e) {
			log.error("error handling verification required:{}",e.getMessage());
		}
	}
	@KafkaListener(topics="fraud.check.clean")
	public void consumeFraudCheckCleanResult(
			@Payload Map<String, Object> payload) {
		
		try {
			String transactionId=(String) payload.get("transactionId");
			transactionService.processCleanResult(transactionId);
			
			
			
		}catch(Exception e) {
			log.error("error processing fraud check result: {}", e.getMessage());
		}
		
	}
	
}
