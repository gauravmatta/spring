package com.example.screeners.controllers;

import java.io.IOException;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.IntStream;

import com.example.screeners.constants.APIConstants;
import com.example.screeners.dtos.AscendingContinuousPatternResult;
import com.example.screeners.dtos.OptionChain;
import com.example.screeners.dtos.OptionSide;
import com.example.screeners.dtos.OptionStrike;
import com.example.screeners.util.BullishPatternFilter;
import com.example.screeners.service.IndexQuoteService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * Serves live index data for the React UI. Spot price comes from Yahoo Finance.
 * Yahoo has no option chains for Indian indices, so strikes are derived from the
 * spot price and option premiums (LTP) are not available yet.
 */
@RestController
@RequestMapping(APIConstants.OPTIONS_BASE)
public class OptionsController {

	private static final int STRIKES_EACH_SIDE = 5;

	public record Strike(int strike, boolean atm) {
	}

	public record IndexOptions(String index, String symbol, double spot, double change,
			double changePercent, double dayHigh, double dayLow, int atmStrike, List<Strike> strikes) {
	}

	private final IndexQuoteService quotes;

	public OptionsController(IndexQuoteService quotes) {
		this.quotes = quotes;
	}

	@GetMapping(APIConstants.OPTIONS_BY_INDEX)
	public IndexOptions options(@PathVariable String index) {
		String key = index.toLowerCase();
		IndexQuoteService.Index meta = IndexQuoteService.INDICES.get(key);
		if (meta == null) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown index: " + index);
		}

		IndexQuoteService.Quote q;
		try {
			q = quotes.getQuote(meta.yahooSymbol());
		}
		catch (IOException | RuntimeException e) {
			throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
					"Could not fetch " + meta.yahooSymbol() + " from Yahoo Finance: " + e.getMessage(), e);
		}

		int step = meta.strikeStep();
		int atm = (int) (Math.round(q.price() / step) * step);
		List<Strike> strikes = IntStream.rangeClosed(-STRIKES_EACH_SIDE, STRIKES_EACH_SIDE)
				.mapToObj(i -> new Strike(atm + i * step, i == 0))
				.toList();

		return new IndexOptions(key, q.symbol(), q.price(), q.change(), q.changePercent(),
				q.dayHigh(), q.dayLow(), atm, strikes);
	}

	/** Candle sizes, in minutes, that the pattern check accepts; these match the frontend dropdown. */
	private static final Set<Integer> TIMEFRAMES = Set.of(1, 5, 15, 30);

	/**
	 * Nifty option listings that an inverted cup and handle on Nifty's live chart does not rule out.
	 *
	 * @param timeframe candle size in minutes of the chart the pattern is checked on
	 */
	@GetMapping(APIConstants.OPTIONS_NIFTY_BEST)
	public OptionChain bestNiftyStrike(@RequestParam(required = false) String expiry,
			@RequestParam(defaultValue = "1") int timeframe) {
		if (!TIMEFRAMES.contains(timeframe)) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
					"timeframe must be one of " + new TreeSet<>(TIMEFRAMES) + " minutes");
		}
		try {
			return quotes.bestNiftyStrike(expiry, timeframe);
		}
		catch (IOException | RuntimeException e) {
			throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
					"Could not build the best Nifty strikes: " + e.getMessage(), e);
		}
	}

	/**
	 * Checks one Nifty strike for an ascending continuous pattern on that contract's live premium chart.
	 *
	 * @param side      {@code CE} or {@code PE}
	 * @param timeframe candle size in minutes
	 */
	@GetMapping(APIConstants.OPTIONS_NIFTY_ASCENDING_CONTINUOUS)
	public AscendingContinuousPatternResult ascendingContinuous(@PathVariable int strike,
			@RequestParam String side, @RequestParam(required = false) String expiry,
			@RequestParam(defaultValue = "5") int timeframe) {
		if (!TIMEFRAMES.contains(timeframe)) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
					"timeframe must be one of " + new TreeSet<>(TIMEFRAMES) + " minutes");
		}
		OptionSide optionSide;
		try {
			optionSide = OptionSide.parse(side);
		}
		catch (IllegalArgumentException e) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage(), e);
		}
		try {
			OptionStrike found = quotes.getNiftyOptionChain(expiry).strikes().stream()
					.filter(s -> s.strike() == strike)
					.findFirst()
					.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
							"No Nifty strike " + strike + " for this expiry"));
			return BullishPatternFilter.ascendingContinuousTrianglePattern(found, optionSide, quotes, timeframe);
		}
		catch (IOException | IllegalArgumentException e) {
			throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
					"Could not check strike " + strike + ": " + e.getMessage(), e);
		}
	}

	/** All Nifty option listings for one expiry (nearest expiry when none is given). */
	@GetMapping(APIConstants.OPTIONS_NIFTY_CHAIN)
	public OptionChain niftyChain(@RequestParam(required = false) String expiry) {
		try {
			return quotes.getNiftyOptionChain(expiry);
		}
		catch (IOException | RuntimeException e) {
			throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
					"Could not fetch Nifty option chain from NSE: " + e.getMessage(), e);
		}
	}
}
