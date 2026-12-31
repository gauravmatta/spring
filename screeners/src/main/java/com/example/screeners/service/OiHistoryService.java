package com.example.screeners.service;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import com.example.screeners.dtos.OiRow;
import com.example.screeners.dtos.OptionChain;
import com.example.screeners.util.OiTrend;
import com.example.screeners.util.OiTrend.Snapshot;
import org.springframework.stereotype.Service;

/**
 * Keeps the open-interest snapshots behind the OI table. NSE and BSE only publish the current numbers, so the
 * history is whatever this application has recorded: each call adds a snapshot, and one that repeats the
 * previous numbers is dropped. History lives in memory, is kept per trading day, and starts empty after a restart.
 */
@Service
public class OiHistoryService {

	private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

	/** A trading day at one-minute polling is about 375 snapshots; this leaves room for several tabs. */
	private static final int MAX_SNAPSHOTS = 2_000;

	private final Map<String, Deque<Snapshot>> history = new ConcurrentHashMap<>();

	/**
	 * Records the chain's current state for these strikes and returns the day's table, oldest row first.
	 *
	 * @param key identifies the series: index, expiry and number of strikes
	 */
	public List<OiRow> record(String key, OptionChain chain, int step, int strikesEachSide) {
		long now = System.currentTimeMillis();
		String dayKey = LocalDate.now(IST) + "|" + key;
		history.keySet().removeIf(k -> !k.startsWith(LocalDate.now(IST) + "|"));

		Snapshot snapshot = OiTrend.snapshot(chain, step, strikesEachSide, now);
		Deque<Snapshot> series = history.computeIfAbsent(dayKey, k -> new ArrayDeque<>());
		List<Snapshot> copy;
		synchronized (series) {
			if (series.isEmpty() || !snapshot.sameNumbersAs(series.peekLast())) {
				series.addLast(snapshot);
				if (series.size() > MAX_SNAPSHOTS) {
					series.removeFirst();
				}
			}
			copy = new ArrayList<>(series);
		}
		return OiTrend.rows(copy);
	}
}
