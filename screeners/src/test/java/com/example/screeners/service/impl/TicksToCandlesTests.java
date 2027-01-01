package com.example.screeners.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.List;

import com.example.screeners.dtos.Candle;
import org.junit.jupiter.api.Test;

class TicksToCandlesTests {

	private static final long MIN = 60_000L;
	/** 2026-12-29 09:15 IST written as if it were UTC, the way NSE stamps its ticks. */
	private static final long OPEN = LocalDateTime.of(2026, 12, 29, 9, 15).atZone(ZoneId.of("UTC")).toEpochSecond() * 1000;

	/** A tick {@code minute} minutes after the 09:15 open. */
	private static List<Double> tick(long minute, double price) {
		return List.of((double) (OPEN + minute * MIN), price);
	}

	/** True UTC epoch seconds of the candle that starts {@code minute} minutes after the 09:15 IST open. */
	private static long start(long minute) {
		return LocalDateTime.of(2026, 12, 29, 9, 15).atZone(ZoneId.of("Asia/Kolkata")).toEpochSecond() + minute * 60;
	}

	/** A tick {@code sec} seconds after the 09:15 open. */
	private static List<Double> tickAt(long sec, double price) {
		return List.of((double) (OPEN + sec * 1_000L), price);
	}

	@Test
	void tenSecondCandlesGroupTicksBySecondsFromTheOpen() {
		List<List<Double>> ticks = List.of(tickAt(0, 10), tickAt(4, 14), tickAt(9, 8), // 0..9 s
				tickAt(10, 11), // 10..19 s, a single tick
				tickAt(31, 13), tickAt(38, 12)); // 30..39 s; nothing in 20..29 s
		List<Candle> candles = IndexQuoteServiceImpl.ticksToSecondCandles(ticks, 10);
		assertEquals(List.of(new Candle(start(0), 10, 14, 8, 8),
				new Candle(start(0) + 10, 11, 11, 11, 11),
				new Candle(start(0) + 30, 13, 13, 12, 12)), candles);
	}

	@Test
	void tenSecondCandlesMatchMinuteCandlesOnTheSameTicks() {
		List<List<Double>> ticks = List.of(tickAt(0, 10), tickAt(20, 14), tickAt(59, 8), tickAt(61, 12));
		// Whatever the 10-second candles do, they must add up to the minute candle they sit inside.
		List<Candle> minute = IndexQuoteServiceImpl.ticksToCandles(ticks, 1);
		List<Candle> tens = IndexQuoteServiceImpl.ticksToSecondCandles(ticks, 10);
		assertEquals(minute.get(0).open(), tens.get(0).open());
		assertEquals(minute.get(0).high(), tens.stream().filter(c -> c.time() < start(1)).mapToDouble(Candle::high).max().getAsDouble());
		assertEquals(minute.get(0).low(), tens.stream().filter(c -> c.time() < start(1)).mapToDouble(Candle::low).min().getAsDouble());
		assertEquals(minute.get(0).close(), tens.stream().filter(c -> c.time() < start(1)).reduce((a, b) -> b).get().close());
	}

	@Test
	void groupsTicksIntoOhlcPerBucket() {
		List<List<Double>> ticks = List.of(tick(0, 10), tick(1, 14), tick(2, 8), tick(4, 12), // bucket 0..4
				tick(5, 11), tick(7, 13)); // bucket 5..9
		List<Candle> candles = IndexQuoteServiceImpl.ticksToCandles(ticks, 5);
		assertEquals(List.of(new Candle(start(0), 10, 14, 8, 12), new Candle(start(5), 11, 13, 11, 13)), candles);
	}

	@Test
	void thirtyMinuteBucketsStartAtTheOpenLikeYahoo() {
		// 09:15 and 09:44 share a candle; 09:45 starts the next one (Yahoo's 30m candles are 09:15, 09:45, ...).
		List<List<Double>> ticks = List.of(tick(0, 10), tick(29, 12), tick(30, 9));
		assertEquals(List.of(new Candle(start(0), 10, 12, 10, 12), new Candle(start(30), 9, 9, 9, 9)),
				IndexQuoteServiceImpl.ticksToCandles(ticks, 30));
	}

	@Test
	void skipsMalformedTicksAndHandlesEmptyInput() {
		assertTrue(IndexQuoteServiceImpl.ticksToCandles(List.of(), 5).isEmpty());
		List<List<Double>> ticks = Arrays.asList(null, List.of(1.0), Arrays.asList(null, 5.0), tick(0, 9));
		assertEquals(List.of(new Candle(start(0), 9, 9, 9, 9)), IndexQuoteServiceImpl.ticksToCandles(ticks, 1));
	}
}
