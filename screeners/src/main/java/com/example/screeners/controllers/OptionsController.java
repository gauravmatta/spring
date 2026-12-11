package com.example.screeners.controllers;

import static com.example.screeners.constants.AppConstants.DEFAULT_BREAKOUT_CANDLES;
import static com.example.screeners.constants.AppConstants.LAST_ENTRY_CUTOFF_MIN;
import static com.example.screeners.constants.AppConstants.MAX_BREAKOUT_CANDLES;
import static com.example.screeners.constants.AppConstants.MAX_LAST_ENTRY_CUTOFF_MIN;
import static com.example.screeners.constants.AppConstants.STRIKES_EACH_SIDE;
import static com.example.screeners.constants.AppConstants.TIMEFRAMES;

import java.io.IOException;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import com.example.screeners.constants.APIConstants;
import com.example.screeners.dtos.AscendingContinuousPatternResult;
import com.example.screeners.dtos.BuyableNowResult;
import com.example.screeners.dtos.OptionChain;
import com.example.screeners.dtos.OptionSide;
import com.example.screeners.dtos.OptionStrike;
import com.example.screeners.util.BullishPatternFilter;
import com.example.screeners.service.IndexQuoteService;
import com.example.screeners.service.IndexQuoteService.TrendPattern;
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
 * spot price and option premiums (LTP) are taken from the NSE option chain. Sensex is a BSE
 * index with no NSE chain, so its LTPs stay empty.
 */
@RestController
@RequestMapping(APIConstants.OPTIONS_BASE)
public class OptionsController {
	/** ceLtp / peLtp are null when the option price is unavailable. */
	public record Strike(int strike, boolean atm, Double ceLtp, Double peLtp) {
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
		Map<Integer, OptionStrike> chain = loadChain(meta);
		List<Strike> strikes = IntStream.rangeClosed(-STRIKES_EACH_SIDE, STRIKES_EACH_SIDE)
				.mapToObj(i -> {
					int strike = atm + i * step;
					OptionStrike listing = chain.get(strike);
					return new Strike(strike, i == 0,
							listing == null || listing.call() == null ? null : listing.call().lastPrice(),
							listing == null || listing.put() == null ? null : listing.put().lastPrice());
				})
				.toList();

		return new IndexOptions(key, q.symbol(), q.price(), q.change(), q.changePercent(),
				q.dayHigh(), q.dayLow(), atm, strikes);
	}

	/** NSE listings by strike for the index's nearest expiry; empty if NSE has none or is unreachable. */
	private Map<Integer, OptionStrike> loadChain(IndexQuoteService.Index meta) {
		if (meta.nseSymbol() == null) {
			return Map.of();
		}
		try {
			return quotes.getIndexOptionChain(meta.nseSymbol(), null).strikes().stream()
					.collect(Collectors.toMap(OptionStrike::strike, Function.identity(), (a, b) -> a));
		}
		catch (IOException | RuntimeException e) {
			return Map.of();
		}
	}

	/**
	 * Nifty option listings that an inverted cup and handle on Nifty's live chart does not rule out.
	 *
	 * @param timeframe candle size in minutes of the chart the pattern is checked on
	 * @param patterns  Nifty chart patterns to apply, comma separated ({@code invertedCup}, {@code roundedTop},
	 *                  {@code rectangle}, {@code cupAndHandle}, {@code triangleBottom}); omitted means all, empty
	 *                  means none
	 * @param triangle  whether each contract's own premium chart must show an ascending continuous triangle;
	 *                  defaults to true, false returns the whole chain left by the Nifty pattern filter
	 */
	@GetMapping(APIConstants.OPTIONS_NIFTY_BEST)
	public OptionChain bestNiftyStrike(@RequestParam(required = false) String expiry,
			@RequestParam(defaultValue = "1") int timeframe,
			@RequestParam(required = false) String patterns,
			@RequestParam(defaultValue = "true") boolean triangle) {
		if (!TIMEFRAMES.contains(timeframe)) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
					"timeframe must be one of " + new TreeSet<>(TIMEFRAMES) + " minutes");
		}
		Set<TrendPattern> selected = parsePatterns(patterns);
		try {
			return quotes.bestNiftyStrike(expiry, timeframe, selected, triangle);
		}
		catch (IOException | RuntimeException e) {
			throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
					"Could not build the best Nifty strikes: " + e.getMessage(), e);
		}
	}

	/**
	 * A short, ranked list of Nifty option contracts that can be bought right now, each with entry, stop-loss and
	 * target. Outside market hours the list is empty and the message says why.
	 *
	 * @param timeframe candle size in minutes the premium and Nifty charts are checked on
	 * @param patterns  Nifty chart patterns that may rule out calls or puts, as for {@code /nifty/best}
	 * @param cutoff    no new entries this many minutes before the 15:30 close
	 * @param breakout  the breakout may be on any of this many latest candles, 1 to
	 *                  {@link com.example.screeners.constants.AppConstants#MAX_BREAKOUT_CANDLES}; 1 means the latest only
	 */
	@GetMapping(APIConstants.OPTIONS_NIFTY_BUYABLE_NOW)
	public BuyableNowResult buyableNow(@RequestParam(required = false) String expiry,
			@RequestParam(defaultValue = "5") int timeframe,
			@RequestParam(required = false) String patterns,
			@RequestParam(defaultValue = "" + LAST_ENTRY_CUTOFF_MIN) int cutoff,
			@RequestParam(defaultValue = "" + DEFAULT_BREAKOUT_CANDLES) int breakout) {
		if (!TIMEFRAMES.contains(timeframe)) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
					"timeframe must be one of " + new TreeSet<>(TIMEFRAMES) + " minutes");
		}
		if (cutoff < 0 || cutoff > MAX_LAST_ENTRY_CUTOFF_MIN) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
					"cutoff must be between 0 and " + MAX_LAST_ENTRY_CUTOFF_MIN + " minutes");
		}
		if (breakout < 1 || breakout > MAX_BREAKOUT_CANDLES) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
					"breakout must be between 1 and " + MAX_BREAKOUT_CANDLES + " candles");
		}
		Set<TrendPattern> selected = parsePatterns(patterns);
		try {
			return quotes.buyableNow(expiry, timeframe, selected, cutoff, breakout);
		}
		catch (IOException | RuntimeException e) {
			throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
					"Could not build the buyable-now list: " + e.getMessage(), e);
		}
	}

	/** Comma-separated pattern ids; null means all, empty means none. */
	private static Set<TrendPattern> parsePatterns(String patterns) {
		if (patterns == null) {
			return EnumSet.allOf(TrendPattern.class);
		}
		Set<TrendPattern> selected = EnumSet.noneOf(TrendPattern.class);
		try {
			for (String id : patterns.split(",")) {
				if (!id.isBlank()) {
					selected.add(TrendPattern.fromId(id.trim()));
				}
			}
		}
		catch (IllegalArgumentException e) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage(), e);
		}
		return selected;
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
