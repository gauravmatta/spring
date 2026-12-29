package com.example.screeners.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.List;

import com.example.screeners.dtos.Candle;
import org.junit.jupiter.api.Test;

class TicksToCandlesTests {

	private static final long MIN = 60_000L;

	private static List<Double> tick(long minute, double price) {
		return List.of((double) (minute * MIN), price);
	}

	@Test
	void groupsTicksIntoOhlcPerBucket() {
		List<List<Double>> ticks = List.of(tick(0, 10), tick(1, 14), tick(2, 8), tick(4, 12), // bucket 0..4
				tick(5, 11), tick(7, 13)); // bucket 5..9
		List<Candle> candles = IndexQuoteServiceImpl.ticksToCandles(ticks, 5);
		assertEquals(List.of(new Candle(10, 14, 8, 12), new Candle(11, 13, 11, 13)), candles);
	}

	@Test
	void skipsMalformedTicksAndHandlesEmptyInput() {
		assertTrue(IndexQuoteServiceImpl.ticksToCandles(List.of(), 5).isEmpty());
		List<List<Double>> ticks = Arrays.asList(null, List.of(1.0), Arrays.asList(null, 5.0), tick(0, 9));
		assertEquals(List.of(new Candle(9, 9, 9, 9)), IndexQuoteServiceImpl.ticksToCandles(ticks, 1));
	}
}
