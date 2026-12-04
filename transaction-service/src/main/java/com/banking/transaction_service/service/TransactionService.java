package com.banking.transaction_service.service;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.apache.kafka.common.Uuid;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;

import com.banking.transaction_service.Entity.Transaction;
import com.banking.transaction_service.Entity.TransactionStatus;
import com.banking.transaction_service.Entity.TransactionType;
import com.banking.transaction_service.Repository.TransactionRepository;
import com.banking.transaction_service.client.AccountServiceClient;
import com.banking.transaction_service.dto.TransactionResponse;
import com.banking.transaction_service.dto.TransferRequest;
import com.banking.transaction_service.event.TransactionCompletedEvent;
import com.banking.transaction_service.event.TransactionInitiatedEvent;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Service
@Slf4j
@RequiredArgsConstructor

public class TransactionService {
	
private final TransactionRepository transactionRepository;
private final AccountServiceClient accountServiceClient;

private final KafkaTemplate<String, Object> kafkaTemplate;
private final RedisTemplate<String, String> redisTemplate;
//kafka topic variables

private static final String TRANSACTION_INITIATED_TOPIC="transaction_initiated";
private static final String TRANSACTION_COMPLETED_TOPIC="transaction_completed";
private static final String TRANSACTION_REFUNDED_TOPIC="transaction_refunded";
private static final String FRAUD_DETECTED_TOPIC="fraud detected";

/*
 * SAGA step-1 : initiate transfer
 * deduct from sender via feign client
 * saves transaction as PROCESSIG
 * publish event to kafka for fraud check
 * @param = request
 * @return
 * */

public TransactionResponse transfer(TransferRequest request) {
	
	//SAGA step-1 : initiate transfer
	log.info("SAGA START - Transfer: {} -> {} amount: {}",
	request.getSenderAccountNumber(),
	request.getReceiverAccountNumber(),
	request.getAmount()
	);
	
	//deduct from sender via feign client
	accountServiceClient.deductBalance(
			request.getSenderAccountNumber(),
			request.getAmount());
	
	Transaction transaction=new Transaction();
	transaction.setSenderAccountNumber(request.getSenderAccountNumber());
	transaction.setReceiverAccountNumber(request.getReceiverAccountNumber());
	transaction.setAmount(request.getAmount());
	transaction.setType(TransactionType.TRANSFER);  
	transaction.setStatus(TransactionStatus.PROCESSING);
	transaction.setDescription(request.getDescription());
	transaction.setReferenceNumber(Uuid.randomUuid().toString());
	
	Transaction savedTransaction=transactionRepository.save(transaction);
	log.info("Transaction saved as PROCESSING: {}",savedTransaction.getId());

	//  SAGA STEP 2 : publish event to kafka for fraud check
	
	TransactionInitiatedEvent event=new TransactionInitiatedEvent(
			savedTransaction.getId(),
			savedTransaction.getSenderAccountNumber(),
			savedTransaction.getReceiverAccountNumber(),
			savedTransaction.getAmount(),
			savedTransaction.getDescription()
			);
	kafkaTemplate.send(TRANSACTION_INITIATED_TOPIC,savedTransaction.getId(),event);
	log.info("SAGA STEP 2 - TransactionInitiatedEvent published: {}", savedTransaction.getId());
	
	return mapToResponse(savedTransaction);
}

public TransactionResponse getTransaction(String transactionId) {
	return mapToResponse(transactionRepository
			.findById(transactionId)
			.orElseThrow(()-> new RuntimeException(
					"Transaction not found: "+transactionId
					)));
}

public List<TransactionResponse> getTransactionHistory(String accountNumber){
	return transactionRepository
			.findBySenderAccountNumberOrderByCreatedAtDesc(accountNumber)
			.stream()
			.map(this::mapToResponse)
			.collect(Collectors.toList());
}


public TransactionResponse verifyOTP(String transactionId,String otp) {
	log.info("OTP verification for the transaction:{}",transactionId);
	
	Transaction transaction=transactionRepository.findById(transactionId)
			.orElseThrow(()->new RuntimeException(
					"Transaction not found"+transactionId
					));
	
	String otpKey="verification:otp" + transactionId;
	String storedOtp=redisTemplate.opsForValue().get(otpKey);
	
	if(storedOtp ==null) {
		//OTP expired
		
		log.warn("OTP Expired for transaction: {}",transactionId);
		
		compensateTransaction(transaction, "OTP expired - transaction cancelled and amount refunded");
		return mapToResponse(transaction);
	}
	if(!storedOtp.equals(otp)) {
		//BLOCK ACCOUNT AND REFUND
		log.warn("wrong otp - blocking account and refunding:{}",transactionId);
		redisTemplate.delete(otpKey);
		blockAccountAndCompensate(transaction,
				"Wrong OTP entered - transaction cancelled, "+
				"account blocked for security");
		
		return mapToResponse(transaction);
	}
	
	//OTP correct - complete transaction
	log.info("otp verified - completing transaction: {}", transactionId);
	redisTemplate.delete(otpKey);
	completeTransaction(transaction);
	return mapToResponse(transaction);
}


private void compensateTransaction(Transaction transaction,String reason) {
	log.warn("SAGA COMPENSATION - refunding: {} amount:: {}",
			transaction.getSenderAccountNumber(),
			transaction.getAmount());
	
	//CREDIT MONEY BACK TO SENDER SYNCHRONOUSLY
	accountServiceClient.creditBalance(
			transaction.getSenderAccountNumber(),
			transaction.getAmount());
	
	transaction.setStatus(TransactionStatus.FLAGGED);
	transaction.setFailureReason(reason +
			" - SAGA Compensation executed, amount refunded at "+LocalDateTime.now());
	
	transactionRepository.save(transaction);
	
	//publish refund event - notification service will alert user

Map<String, Object>refundEvent=new HashMap<>();
refundEvent.put("transactionId", transaction.getId());
refundEvent.put("senderAccountNumber", transaction.getSenderAccountNumber());
refundEvent.put("amount",transaction.getAmount());
refundEvent.put("reason", reason);

kafkaTemplate.send(TRANSACTION_REFUNDED_TOPIC,transaction.getId(),refundEvent);
log.info("SAGA COMPENSATION COMPLETE - {} refunded to {}",
		transaction.getAmount(),
		transaction.getSenderAccountNumber()
		);
}
 

private void blockAccountAndCompensate(Transaction transaction,String reason) {
	
	//Publish fraud.detected -> Account Service will block account
	
	Map<String, Object>fraudEvent=new HashMap<>();
	
	fraudEvent.put("transactionId", transaction.getId());
	fraudEvent.put("accountNumber", transaction.getSenderAccountNumber());
	fraudEvent.put("reason", reason);
	
	
	kafkaTemplate.send(FRAUD_DETECTED_TOPIC,transaction.getSenderAccountNumber(),fraudEvent);
	log.warn("Fraud.detected published - account will be blocked, kindly contact to the bank",
			transaction.getSenderAccountNumber());
	
	
	//SAGA COMPENSATION - refund sender
	compensateTransaction(transaction, reason);

}

private void completeTransaction(Transaction transaction) {
	transaction.setStatus(TransactionStatus.COMPLETED);
	transaction.setCompletedAt(LocalDateTime.now());
	transactionRepository.save(transaction);
	
	TransactionCompletedEvent completedEvent=new TransactionCompletedEvent(
			transaction.getId(),	
			transaction.getSenderAccountNumber(),
			transaction.getReceiverAccountNumber(),
			transaction.getAmount(),
			transaction.getDescription()
			);
			
	kafkaTemplate.send(TRANSACTION_COMPLETED_TOPIC,transaction.getId(),completedEvent);
	
	log.info("SAGA COMPLETED - Transaction {} completed",
			transaction.getId());

}

public void processCleanResult(String transactionId) {
	Transaction transaction=transactionRepository.findById(transactionId)
			.orElseThrow(()->new RuntimeException(
					"Transaction not found"+transactionId
					));
	
	if(transaction.getStatus() !=TransactionStatus.PROCESSING) {
		log.warn("Transaction {} not PROCESSING - skipping ",transactionId);
		return;
	}
	
	completeTransaction(transaction);
}

private TransactionResponse mapToResponse(Transaction transaction) {
	TransactionResponse response=new TransactionResponse();
	response.setId(transaction.getId());
	response.setSenderAccountNumber(transaction.getSenderAccountNumber());
	response.setReceiverAccountNumber(transaction.getReceiverAccountNumber());
	response.setAmount(transaction.getAmount());
	response.setType(transaction.getType());
	response.setStatus(transaction.getStatus());
	response.setDescription(transaction.getDescription());
	response.setReferenceNumber(transaction.getReferenceNumber());
	response.setFailureReason(transaction.getFailureReason());
	response.setCreatedAt(transaction.getCreatedAt());
	response.setCompletedAt(transaction.getCompletedAt());
	
	return response;
	
}

}
