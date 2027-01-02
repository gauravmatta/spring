package com.example.screeners.controllers;

import static com.example.screeners.constants.AppConstants.DEFAULT_BREAKOUT_CANDLES;
import static com.example.screeners.constants.AppConstants.LAST_ENTRY_CUTOFF_MIN;
import static com.example.screeners.constants.AppConstants.MAX_BREAKOUT_CANDLES;
import static com.example.screeners.constants.AppConstants.MAX_LAST_ENTRY_CUTOFF_MIN;
import static com.example.screeners.constants.AppConstants.STRIKES_EACH_SIDE;
import static com.example.screeners.constants.AppConstants.TICK_CANDLE_SECONDS;
import static com.example.screeners.constants.AppConstants.TIMEFRAMES;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import com.example.screeners.constants.APIConstants;
import com.example.screeners.dtos.AscendingContinuousPatternResult;
import com.example.screeners.dtos.BuyableNowResult;
import com.example.screeners.dtos.Candle;
import com.example.screeners.dtos.OptionChain;
import com.example.screeners.dtos.OptionLeg;
import com.example.screeners.dtos.OptionSide;
import com.example.screeners.dtos.OptionStrike;
import com.example.screeners.dtos.OiRow;
import com.example.screeners.util.BullishPatternFilter;
import com.example.screeners.util.OiTrend;
import com.example.screeners.service.BseOptionService;
import com.example.screeners.service.OiHistoryService;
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
			double changePercent, double dayOpen, double dayHigh, double dayLow, int atmStrike,
			List<Strike> strikes) {
	}

	/**
	 * Intraday candles of an index or one of its option contracts, oldest first; the last one is still forming.
	 * {@code closes} repeats each candle's close for charts that only need a price series.
	 */
	public record IndexChart(String index, String symbol, String contract, int timeframe, int seconds,
			List<Candle> candles, List<Double> closes) {

		/** Candles of {@code timeframe} minutes; {@code seconds} is 0. */
		static IndexChart of(String index, String symbol, String contract, int timeframe, List<Candle> candles) {
			return new IndexChart(index, symbol, contract, timeframe, 0, candles,
					candles.stream().map(Candle::close).toList());
		}

		/** Candles of {@code seconds} seconds; {@code timeframe} is 0. */
		static IndexChart ofSeconds(String index, String symbol, String contract, int seconds,
				List<Candle> candles) {
			return new IndexChart(index, symbol, contract, 0, seconds, candles,
					candles.stream().map(Candle::close).toList());
		}
	}

	/** One option contract that can be charted; {@code identifier} is what the chart endpoint's {@code contract} takes. */
	public record Contract(String identifier, int strike, String side, String label, double lastPrice, boolean atm) {
	}

	public record IndexContracts(String index, String expiry, List<Contract> contracts) {
	}

	/** Most strikes either side of the money the OI table accepts; matches the form's upper limit. */
	private static final int MAX_OI_STRIKES = 200;

	private final IndexQuoteService quotes;
	private final BseOptionService bse;
	private final OiHistoryService oiHistory;

	public OptionsController(IndexQuoteService quotes, BseOptionService bse, OiHistoryService oiHistory) {
		this.quotes = quotes;
		this.bse = bse;
		this.oiHistory = oiHistory;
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
				q.dayOpen(), q.dayHigh(), q.dayLow(), atm, strikes);
	}

	/**
	 * Intraday chart data for an index, or for one of its option contracts when {@code contract} is given.
	 *
	 * @param timeframe candle size in minutes: 1, 5, 15 or 30
	 * @param contract  identifier from {@code /{index}/contracts}; omitted charts the index itself
	 * @param seconds   candle size in seconds (10), instead of {@code timeframe}. Only for an option contract: its
	 *                  premium ticks arrive about every 10 seconds, while the index's candles are never finer
	 *                  than a minute.
	 */
	@GetMapping(APIConstants.OPTIONS_INDEX_CHART)
	public IndexChart indexChart(@PathVariable String index, @RequestParam(defaultValue = "5") int timeframe,
			@RequestParam(required = false) String contract, @RequestParam(defaultValue = "0") int seconds) {
		IndexQuoteService.Index meta = findIndex(index);
		if (seconds != 0) {
			if (contract == null || contract.isBlank()) {
				throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
						"seconds candles are only available for an option contract");
			}
			if (!TICK_CANDLE_SECONDS.contains(seconds)) {
				throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
						"seconds must be one of " + new TreeSet<>(TICK_CANDLE_SECONDS));
			}
		}
		else if (!TIMEFRAMES.contains(timeframe)) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
					"timeframe must be one of " + new TreeSet<>(TIMEFRAMES) + " minutes");
		}
		String key = index.toLowerCase();
		if (contract == null || contract.isBlank()) {
			try {
				return IndexChart.of(key, meta.yahooSymbol(), null, timeframe,
						quotes.getIntradayCandles(meta.yahooSymbol(), timeframe));
			}
			catch (IOException | RuntimeException e) {
				throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
						"Could not fetch " + meta.yahooSymbol() + " chart from Yahoo Finance: " + e.getMessage(), e);
			}
		}
		try {
			// Only identifiers the exchange lists for this index are passed on, never arbitrary client input.
			OptionChain chain;
			if (meta.nseSymbol() != null) {
				chain = quotes.getIndexOptionChain(meta.nseSymbol(), null);
			}
			else if (meta.bseScripCode() != null) {
				chain = bse.getOptionChain(meta.bseScripCode(), null);
			}
			else {
				chain = null;
			}
			boolean listed = chain != null && chain.strikes().stream()
					.flatMap(s -> Stream.of(s.call(), s.put()))
					.anyMatch(l -> l != null && contract.equals(l.identifier()));
			if (!listed) {
				throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown contract for " + key + ": " + contract);
			}
			boolean onNse = meta.nseSymbol() != null;
			if (seconds != 0) {
				return IndexChart.ofSeconds(key, meta.yahooSymbol(), contract, seconds, onNse
						? quotes.getOptionIntradayCandlesBySeconds(contract, seconds)
						: bse.getOptionIntradayCandlesBySeconds(contract, seconds));
			}
			return IndexChart.of(key, meta.yahooSymbol(), contract, timeframe, onNse
					? quotes.getOptionIntradayCandles(contract, timeframe)
					: bse.getOptionIntradayCandles(contract, timeframe));
		}
		catch (IOException | RuntimeException e) {
			if (e instanceof ResponseStatusException rse) {
				throw rse;
			}
			throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Could not fetch the contract chart from "
					+ (meta.nseSymbol() != null ? "NSE" : "BSE") + ": " + e.getMessage(), e);
		}
	}

	/**
	 * Near-the-money calls and puts of an index for its nearest expiry, to pick from for a premium chart.
	 * Nifty and Bank Nifty come from NSE; Sensex comes from BSE, which lists its options.
	 */
	@GetMapping(APIConstants.OPTIONS_INDEX_CONTRACTS)
	public IndexContracts contracts(@PathVariable String index) {
		IndexQuoteService.Index meta = findIndex(index);
		String key = index.toLowerCase();
		if (meta.nseSymbol() == null && meta.bseScripCode() == null) {
			return new IndexContracts(key, null, List.of());
		}
		String exchange = meta.nseSymbol() != null ? "NSE" : "BSE";
		try {
			OptionChain chain = meta.nseSymbol() != null
					? quotes.getIndexOptionChain(meta.nseSymbol(), null)
					: bse.getOptionChain(meta.bseScripCode(), null);
			int step = meta.strikeStep();
			int atm = (int) (Math.round(chain.underlyingValue() / step) * step);
			List<Contract> contracts = new ArrayList<>();
			for (OptionStrike s : chain.strikes()) {
				if (Math.abs(s.strike() - atm) > (long) STRIKES_EACH_SIDE * step) {
					continue;
				}
				addContract(contracts, s.strike(), "CE", s.call(), s.strike() == atm);
				addContract(contracts, s.strike(), "PE", s.put(), s.strike() == atm);
			}
			contracts.sort(Comparator.comparingInt(Contract::strike).thenComparing(Contract::side));
			return new IndexContracts(key, chain.expiry(), contracts);
		}
		catch (IOException | RuntimeException e) {
			throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
					"Could not fetch " + index + " option contracts from " + exchange + ": " + e.getMessage(), e);
		}
	}

	/**
	 * Option expiry dates of an index, nearest first, as {@code 31-Dec-2026}. Nifty and Bank Nifty come from NSE;
	 * Sensex options are listed on BSE, so its dates come from there.
	 */
	@GetMapping(APIConstants.OPTIONS_INDEX_EXPIRIES)
	public List<String> expiries(@PathVariable String index) {
		IndexQuoteService.Index meta = findIndex(index);
		try {
			if (meta.nseSymbol() != null) {
				return quotes.getIndexExpiryDates(meta.nseSymbol());
			}
			if (meta.bseScripCode() != null) {
				return bse.getExpiryDates(meta.bseScripCode());
			}
			return List.of();
		}
		catch (IOException | RuntimeException e) {
			String exchange = meta.nseSymbol() != null ? "NSE" : "BSE";
			throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
					"Could not fetch " + index + " expiry dates from " + exchange + ": " + e.getMessage(), e);
		}
	}

	/** The OI table for an index: one row per recorded snapshot, oldest first, with the chain's own timestamp. */
	public record OiTable(String index, String expiry, int strikes, double ltp, String asOf, int atmStrike,
			String source, Day day, List<Integer> strikePrices, List<OiRow> rows) {
	}

	/** The index's session so far; null fields when Yahoo could not be reached, so the OI table still loads. */
	public record Day(Double open, Double high, Double low) {
	}

	/**
	 * How open interest is changing around the money. Each call records a snapshot of the change in call and put
	 * open interest over the {@code strikes} strikes nearest the index level, and returns the day's snapshots as
	 * rows. Poll it to build the trend: the exchanges publish only the current numbers.
	 *
	 * @param strikes how many strikes to sum over, chosen nearest the money
	 * @param expiry  expiry as {@code /{index}/expiries} lists it; omitted for the nearest
	 */
	@GetMapping(APIConstants.OPTIONS_INDEX_OI)
	public OiTable oi(@PathVariable String index, @RequestParam int strikes,
			@RequestParam(required = false) String expiry) {
		if (strikes < 1 || strikes > MAX_OI_STRIKES) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
					"strikes must be between 1 and " + MAX_OI_STRIKES);
		}
		IndexQuoteService.Index meta = findIndex(index);
		try {
			OptionChain chain;
			if (meta.nseSymbol() != null) {
				chain = quotes.getIndexOptionChain(meta.nseSymbol(), expiry);
			}
			else if (meta.bseScripCode() != null) {
				chain = bse.getOptionChain(meta.bseScripCode(), expiry);
			}
			else {
				throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No option chain for " + index);
			}
			String key = index.toLowerCase() + "|" + chain.expiry() + "|" + strikes;
			List<OiRow> rows = oiHistory.record(key, chain, strikes);
			return new OiTable(index.toLowerCase(), chain.expiry(), strikes, chain.underlyingValue(),
					chain.timestamp(), OiTrend.atmStrike(chain, meta.strikeStep()),
					meta.nseSymbol() != null ? "NSE" : "BSE", day(meta),
					OiTrend.strikesInWindow(chain, strikes), rows);
		}
		catch (IOException | RuntimeException e) {
			if (e instanceof ResponseStatusException status) {
				throw status;
			}
			String exchange = meta.nseSymbol() != null ? "NSE" : "BSE";
			throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
					"Could not fetch " + index + " open interest from " + exchange + ": " + e.getMessage(), e);
		}
	}

	/**
	 * Open, high and low of the index's session from Yahoo. A failed or empty quote is not an error here: the
	 * OI numbers come from the exchange and are still worth showing, so the day's range is simply left blank.
	 */
	private Day day(IndexQuoteService.Index meta) {
		try {
			IndexQuoteService.Quote q = quotes.getQuote(meta.yahooSymbol());
			return new Day(positive(q.dayOpen()), positive(q.dayHigh()), positive(q.dayLow()));
		}
		catch (IOException | RuntimeException e) {
			return new Day(null, null, null);
		}
	}

	/** The quote reports 0 for a value Yahoo didn't give. */
	private static Double positive(double v) {
		return v > 0 ? v : null;
	}

	private static void addContract(List<Contract> out, int strike, String side, OptionLeg leg, boolean atm) {
		if (leg != null && leg.identifier() != null && !leg.identifier().isBlank()) {
			out.add(new Contract(leg.identifier(), strike, side, strike + " " + side, leg.lastPrice(), atm));
		}
	}

	private static IndexQuoteService.Index findIndex(String index) {
		IndexQuoteService.Index meta = IndexQuoteService.INDICES.get(index.toLowerCase());
		if (meta == null) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown index: " + index);
		}
		return meta;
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
