package com.banking.transaction_service.event;

import java.math.BigDecimal;

import lombok.AllArgsConstructor;
import lombok.Data;

@Data
@AllArgsConstructor
public class TransactionCompletedEvent {

	 private String transactionId;
	    private String senderAccountNumber;
	    private String receiverAccountNumber;
	    private BigDecimal amount;
	    private String description;
	
	
	
}
