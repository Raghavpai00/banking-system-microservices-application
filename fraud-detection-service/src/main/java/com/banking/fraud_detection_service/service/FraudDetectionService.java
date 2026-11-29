package com.banking.fraud_detection_service.service;

import java.util.Map;

import org.springframework.stereotype.Service;

import lombok.extern.slf4j.Slf4j;

@Service
@Slf4j
public class FraudDetectionService {
public void checkTransaction(Map<String,Object> payload) {
	String transactionId=(String) payload.get("transactionId");
}
	
	
	
	
}
