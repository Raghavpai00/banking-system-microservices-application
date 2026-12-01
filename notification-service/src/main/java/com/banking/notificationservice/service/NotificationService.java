package com.banking.notificationservice.service;

import java.util.Map;

import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Service;

import lombok.extern.slf4j.Slf4j;

@Service
@Slf4j
public class NotificationService {

	@KafkaListener(topics="transaction.otp.generated")
	public void consumeOtpGenerated(
			@Payload Map<String, Object>payload) {
		
		try {
			String accountNumber=(String) payload.get("accountNumber");
			String otp=(String)payload.get("otp");
			String transactionId=(String) payload.get("transactionId");
			String amount=payload.get("amount").toString();
			String reason=(String)payload.get("reason");
			
			sendAlert(accountNumber,
					"TRANSACTION VERIFICATION REQUIRED",
					String.format(
							"Suspicious Activity Detected On Your Account: "+
							"Reason: %s"+
							"A transaction of %s is pending verification. "+ 
							"Your OTP is:%s.Valid for  minutes. "+
							"if this wasn`t you - ignore this message."
							)
					
					); 
			
		}
		catch(Exception e) {
		log.error("error sending OTP notification"+e.getMessage());	
		}
	}
	
	private void sendAlert(String accountNumber,String suject,String message) {
		// we are going to add the code to send alerts to the users
		//credit alerts,debit alerts,fraud alerts,debit alerts,suspicious activity detected alert,otp alert
	}
}
