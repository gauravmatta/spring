package com.example.screeners.dtos;

import java.util.List;

public record OptionChain(String symbol, String expiry, double underlyingValue, String timestamp,
		List<String> expiryDates, List<OptionStrike> strikes) {
}
