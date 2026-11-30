package com.banking.fraud_detection_service.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;

import com.banking.fraud_detection_service.client.AccountServiceClient;
import com.banking.fraud_detection_service.model.FraudCheckResult;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Service
@Slf4j
@RequiredArgsConstructor
public class FraudDetectionService {
	
	private final AccountServiceClient accountServiceClient;
	private final KafkaTemplate<String, Object> kafkaTemplet;
	private final RedisTemplate<String,Object> redisTemplate;
	
	@Value("${fraud.max-transaction-per-minute}")
	private int maxTransactionsPerMinute;

	@Value("${fraud.suspicious-amount-multiplier}")
	private double suspiciousAmountMultiplier;
	
	@Value("${fraud.max-balance-percentage}")
	private double maxBalancePercentage;
	
	private static final String VERIFICATION_REQUIRED_TOPIC = "verification.required";
	private static final String FRAUD_CHECK_CLEAN_RESULT_TOPIC = "fraud.check.clean";
	
	
	
public void checkTransaction(Map<String,Object> payload) {
	String transactionId=(String) payload.get("transactionId");
	String accountNumber=(String) payload.get("senderAccountNumber");
	BigDecimal amount=new BigDecimal(payload.get("amount").toString());
	
	
	//fetch the real balance from account services
	
	BigDecimal senderBalance=accountServiceClient.getBalance(accountNumber);
	
	log.info("checking transaction: {} account: {} amount: {} balance: {}",
			transactionId, accountNumber, senderBalance);
	
	FraudCheckResult result=performFraudChecks(accountNumber, amount, senderBalance);
	
	if(result.isFraud()) {
		log.info("Suspicious activity detected - account: {}"+
				"reason: {} - requested OTP verification ",
				accountNumber, result.getReason());
		
		Map<String,Object> verificationEvent=new HashMap<>();
		verificationEvent.put("transactionId",transactionId);
		verificationEvent.put("accountNumber", accountNumber);
		verificationEvent.put("amount", amount);
		verificationEvent.put("reason", result.getReason());

		kafkaTemplet.send(VERIFICATION_REQUIRED_TOPIC, transactionId,verificationEvent);
		
	}
	else {
		//transaction is clean
		log.info("Transaction clean");
		
		Map<String , Object>transactionCleanEvent=new HashMap<>();
		transactionCleanEvent.put("transactionId", transactionId);
		transactionCleanEvent.put("isFraud", false);
		transactionCleanEvent.put("reason", null);


	kafkaTemplet.send(FRAUD_CHECK_CLEAN_RESULT_TOPIC,transactionId,transactionCleanEvent);
	}
	
}


private FraudCheckResult performFraudChecks(
		String accountNumber, 
		BigDecimal amount, 
		BigDecimal senderBalance) {
	
	//patterns of fraud
	
	//Pattern 1] velocity check:speed of transactions
	// fraudsters are not do transactions manually instead they write script that do number of transactions at same time 
	// we consider if 5 or more transactions are taking simultaniously(within 60 seconds) then this is suspicious.
	//after founding that this is suspicious we ask user to verification
	//if it is user then no worries else block
	
	if(isVelocityExceeded(accountNumber)) {
		return new FraudCheckResult(
				true, " Too many transactions in 60 seconds"+
		" - Velocity limit exceded");
	}
	
	
	//Pattern 2]more than avg amount transaction
	//at first we get avg amount of user account eg 2000
	//now user tries to send amount more than avg eg 15000 which marks transaction suspicious 
	//now transfer request to our verification window
	//if it is user then no worries else block
	
	if(isAmountSuspicious(accountNumber ,amount)) {
		return new FraudCheckResult(
				true, " Unusual transaction amount"+
		" -  exceeds 3x your average");
	}
	
	//Pattern 3]90% of users balance
	//if the amount is more than 90 % of total balance then mark the transaction as suspicious
	//now transfer request to our verification window 
	//if it is user then no worries else block
	
	if(senderBalance.compareTo(BigDecimal.ZERO)>0 && isBalanceCheckFailed(senderBalance, amount)) {
		return new FraudCheckResult(
				true, " transaction exceed 90% of account balance");
	}
	
	return new FraudCheckResult(false, null);
	
}

private boolean isVelocityExceeded(String accountNumber) {
	String key="fraud:velocity"+accountNumber;
	Long count=redisTemplate.opsForValue().increment(key);
	
	if(count!=null && count==1) {
		redisTemplate.expire(key, 60,TimeUnit.SECONDS);
	}
	log.info("Velocity check - amount: {} count: {}/{}",
			accountNumber, count, maxTransactionsPerMinute);
	
	return count !=null && count>maxTransactionsPerMinute;
}
	
	private boolean isAmountSuspicious(String accountNumber ,BigDecimal amount) {
		String avgKey = "fraud:avg-amount"+accountNumber;
		String avgStr=(String) redisTemplate.opsForValue().get(avgKey);
		
		if(avgStr==null) {
			redisTemplate.opsForValue().set(avgKey,amount.toString());
			return false;
		}
		
		BigDecimal avgAmount=new BigDecimal(avgStr);
		BigDecimal threshold=avgAmount.multiply(
				BigDecimal.valueOf(suspiciousAmountMultiplier));
		
		//update running avg
		
		BigDecimal newAvg=avgAmount.add(amount)
				.divide(BigDecimal.valueOf(2),2,RoundingMode.HALF_UP);
		
	redisTemplate.opsForValue().set(avgKey, newAvg.toString());
	
	log.info("Amount check - ammount:{} threshhold:{} suspicious: {}",
			amount,threshold,amount.compareTo(threshold)>0);
	
	return amount.compareTo(threshold)>0;
	}
	
	private boolean isBalanceCheckFailed(BigDecimal senderBalance,BigDecimal amount) {
		BigDecimal maxAllowed=senderBalance.multiply(
				BigDecimal.valueOf(maxBalancePercentage));
		log.info("Balance check - amount: {} - maxAllowed: {} suspicious: {}",
				amount,maxAllowed,amount.compareTo(maxAllowed)>0);
		
		return amount.compareTo(maxAllowed)>0;
	}
}
