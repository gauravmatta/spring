package com.example.screeners.service;

import java.io.IOException;
import java.util.List;

import com.example.screeners.dtos.OptionChain;

/**
 * Option data from BSE India, the exchange that lists Sensex options (NSE has no Sensex chain).
 */
public interface BseOptionService {

	/**
	 * Option expiry dates BSE lists for an index, nearest first, in the same {@code 31-Dec-2026} format NSE uses.
	 *
	 * @param scripCode BSE underlying code of the index, e.g. 1 for Sensex
	 */
	List<String> getExpiryDates(int scripCode) throws IOException;

	/**
	 * Every strike of an index's option chain for one expiry, shaped like NSE's chain so the same code reads both.
	 *
	 * @param scripCode BSE underlying code of the index, e.g. 1 for Sensex
	 * @param expiry    expiry as {@link #getExpiryDates} lists it, e.g. {@code 31-Dec-2026}; null or blank for the nearest
	 */
	OptionChain getOptionChain(int scripCode, String expiry) throws IOException;
}
