package com.example.screeners.service.impl;

import static com.example.screeners.constants.AppConstants.BROWSER_UA;
import static com.example.screeners.constants.AppConstants.BULL_CHECK_STRIKES_EACH_SIDE;
import static com.example.screeners.constants.AppConstants.BUYABLE_MAX_PICKS;
import static com.example.screeners.constants.AppConstants.CHAIN_TTL;
import static com.example.screeners.constants.AppConstants.INTRADAY_TTL;
import static com.example.screeners.constants.AppConstants.LIVE_CANDLE_TTL;
import static com.example.screeners.constants.AppConstants.IST;
import static com.example.screeners.constants.AppConstants.QUOTE_TTL;
import static com.example.screeners.constants.AppConstants.TICK_CANDLE_SECONDS;
import static com.example.screeners.constants.AppConstants.YAHOO_RANGES;

import java.io.IOException;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;

import com.example.screeners.constants.APIConstants;
import com.example.screeners.dtos.AscendingContinuousPatternResult;
import com.example.screeners.dtos.BearishRectangleResult;
import com.example.screeners.dtos.BuyableNowResult;
import com.example.screeners.dtos.BuyablePick;
import com.example.screeners.dtos.Candle;
import com.example.screeners.dtos.CupAndHandleResult;
import com.example.screeners.dtos.InvertedCupAndHandleResult;
import com.example.screeners.dtos.TriangleBottomResult;
import com.example.screeners.dtos.OptionChain;
import com.example.screeners.dtos.OptionLeg;
import com.example.screeners.dtos.OptionSide;
import com.example.screeners.dtos.OptionStrike;
import com.example.screeners.dtos.RoundedTopResult;
import com.example.screeners.service.IndexQuoteService;
import com.example.screeners.util.BearishPatternFilter;
import com.example.screeners.util.BullishPatternFilter;
import com.example.screeners.util.BuyableNowFilter;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Index quotes come from Yahoo Finance's public chart endpoint. Option chains come from
 * NSE's website API, because Yahoo has no option data for Indian indices.
 *
 * The YahooFinanceAPI Java library was not used: it calls /v7/finance/quote, which
 * Yahoo now rejects with HTTP 401. The /v8/finance/chart endpoint still works unauthenticated.
 *
 * NSE's API is unofficial and only answers requests that carry the cookies NSE sets when
 * its option-chain page is visited, so the client keeps a cookie store and "warms up" first.
 */
@Service
public class IndexQuoteServiceImpl implements IndexQuoteService {


	// ---- Yahoo chart response ----

	@JsonIgnoreProperties(ignoreUnknown = true)
	record ChartResponse(Chart chart) {
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	record Chart(List<Result> result, Object error) {
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	record Result(Meta meta, List<Long> timestamp, Indicators indicators) {
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	record Indicators(List<PriceSeries> quote) {
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	record PriceSeries(List<Double> open, List<Double> high, List<Double> low, List<Double> close) {
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	record Meta(String symbol, Double regularMarketPrice, Double regularMarketDayHigh,
			Double regularMarketDayLow, Double chartPreviousClose) {
	}

	// ---- NSE responses ----

	@JsonIgnoreProperties(ignoreUnknown = true)
	record NseContractInfo(List<String> expiryDates) {
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	record NseChainResponse(NseRecords records) {
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	record NseRecords(List<NseRow> data, String timestamp, Double underlyingValue, List<String> expiryDates) {
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	record NseRow(Integer strikePrice, @JsonProperty("CE") NseLeg ce, @JsonProperty("PE") NseLeg pe) {
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	record NseLeg(Double lastPrice, Double change, Double pChange, Long openInterest,
			Long changeinOpenInterest, Double impliedVolatility, Long totalTradedVolume,
			Double buyPrice1, Double sellPrice1, String identifier) {
	}

	/** Intraday ticks of one contract: [epoch millis, price] pairs, oldest first (NSE's spelling). */
	@JsonIgnoreProperties(ignoreUnknown = true)
	record NseContractChart(String identifier, List<List<Double>> grapthData) {
	}

	private record Cached<T>(T value, long fetchedAtNanos) {
		boolean isFresh(Duration ttl) {
			return System.nanoTime() - fetchedAtNanos < ttl.toNanos();
		}
	}

	private final RestClient yahoo = RestClient.builder()
			.baseUrl(APIConstants.YAHOO_BASE_URL)
			.defaultHeader("User-Agent", "Mozilla/5.0")
			.build();

	private final RestClient nse = RestClient.builder()
			.requestFactory(new JdkClientHttpRequestFactory(HttpClient.newBuilder()
					.cookieHandler(new CookieManager(null, CookiePolicy.ACCEPT_ALL))
					.followRedirects(HttpClient.Redirect.NORMAL)
					.connectTimeout(Duration.ofSeconds(10))
					.build()))
			.baseUrl(APIConstants.NSE_BASE_URL)
			.defaultHeader("User-Agent", BROWSER_UA)
			.defaultHeader("Accept-Language", "en-US,en;q=0.9")
			.build();

	private final Map<String, Cached<Quote>> quoteCache = new ConcurrentHashMap<>();
	private final Map<String, Cached<OptionChain>> chainCache = new ConcurrentHashMap<>();
	private final Map<String, Cached<List<Double>>> intradayCache = new ConcurrentHashMap<>();
	private final Map<String, Cached<List<Candle>>> candleCache = new ConcurrentHashMap<>();
	private final Map<String, Cached<List<List<Double>>>> optionTickCache = new ConcurrentHashMap<>();
	private volatile boolean nseWarmedUp;

	private static final DateTimeFormatter AS_OF = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");



	/** The session's open from the day's candle; 0 when Yahoo has none yet. */
	private static double dayOpen(Result result) {
		if (result.indicators() == null || result.indicators().quote() == null
				|| result.indicators().quote().isEmpty()) {
			return 0;
		}
		List<Double> opens = result.indicators().quote().get(0).open();
		if (opens == null || opens.isEmpty() || opens.get(0) == null) {
			return 0;
		}
		return round2(opens.get(0));
	}

	@Override
	public Quote getQuote(String yahooSymbol) throws IOException {
		Cached<Quote> cached = quoteCache.get(yahooSymbol);
		if (cached != null && cached.isFresh(QUOTE_TTL)) {
			return cached.value();
		}

		ChartResponse body = yahoo.get()
				.uri(APIConstants.YAHOO_CHART_DAILY, yahooSymbol)
				.retrieve()
				.body(ChartResponse.class);

		if (body == null || body.chart() == null || body.chart().result() == null
				|| body.chart().result().isEmpty() || body.chart().result().get(0).meta() == null
				|| body.chart().result().get(0).meta().regularMarketPrice() == null) {
			throw new IOException("No quote returned by Yahoo for " + yahooSymbol);
		}

		Meta m = body.chart().result().get(0).meta();
		double price = m.regularMarketPrice();
		double prev = m.chartPreviousClose() == null ? price : m.chartPreviousClose();
		double change = price - prev;
		double changePct = prev == 0 ? 0 : change / prev * 100;

		// Yahoo leaves regularMarketOpen empty for indices, so the open comes from the day's candle.
		Quote quote = new Quote(yahooSymbol, price, round2(change), round2(changePct),
				dayOpen(body.chart().result().get(0)),
				orZero(m.regularMarketDayHigh()), orZero(m.regularMarketDayLow()), prev);
		quoteCache.put(yahooSymbol, new Cached<>(quote, System.nanoTime()));
		return quote;
	}



	@Override
	public List<Double> getIntradayCloses(String yahooSymbol, int timeframeMinutes) throws IOException {
		String range = YAHOO_RANGES.get(timeframeMinutes);
		if (range == null) {
			throw new IllegalArgumentException("Unsupported timeframe " + timeframeMinutes
					+ " minutes; supported: " + new TreeSet<>(YAHOO_RANGES.keySet()));
		}
		String cacheKey = yahooSymbol + "|" + timeframeMinutes;
		Cached<List<Double>> cached = intradayCache.get(cacheKey);
		if (cached != null && cached.isFresh(INTRADAY_TTL)) {
			return cached.value();
		}

		// Yahoo serves these candle sizes itself (interval=1m, 5m, 15m, 30m).
		ChartResponse body = yahoo.get()
				.uri(APIConstants.YAHOO_CHART_INTRADAY, yahooSymbol,
						timeframeMinutes, range)
				.retrieve()
				.body(ChartResponse.class);

		if (body == null || body.chart() == null || body.chart().result() == null
				|| body.chart().result().isEmpty()) {
			throw new IOException("No intraday prices returned by Yahoo for " + yahooSymbol);
		}
		Indicators indicators = body.chart().result().get(0).indicators();
		if (indicators == null || indicators.quote() == null || indicators.quote().isEmpty()
				|| indicators.quote().get(0).close() == null) {
			throw new IOException("No intraday closing prices returned by Yahoo for " + yahooSymbol);
		}

		// Yahoo uses null for candles without a trade; drop them.
		List<Double> closes = indicators.quote().get(0).close().stream()
				.filter(Objects::nonNull)
				.toList();
		intradayCache.put(cacheKey, new Cached<>(closes, System.nanoTime()));
		return closes;
	}

	@Override
	public List<Candle> getIntradayCandles(String yahooSymbol, int timeframeMinutes) throws IOException {
		String range = YAHOO_RANGES.get(timeframeMinutes);
		if (range == null) {
			throw new IllegalArgumentException("Unsupported timeframe " + timeframeMinutes
					+ " minutes; supported: " + new TreeSet<>(YAHOO_RANGES.keySet()));
		}
		String cacheKey = yahooSymbol + "|" + timeframeMinutes;
		Cached<List<Candle>> cached = candleCache.get(cacheKey);
		if (cached != null && cached.isFresh(LIVE_CANDLE_TTL)) {
			return cached.value();
		}

		ChartResponse body = yahoo.get()
				.uri(APIConstants.YAHOO_CHART_INTRADAY, yahooSymbol, timeframeMinutes, range)
				.retrieve()
				.body(ChartResponse.class);

		if (body == null || body.chart() == null || body.chart().result() == null
				|| body.chart().result().isEmpty()) {
			throw new IOException("No intraday prices returned by Yahoo for " + yahooSymbol);
		}
		Indicators indicators = body.chart().result().get(0).indicators();
		if (indicators == null || indicators.quote() == null || indicators.quote().isEmpty()) {
			throw new IOException("No intraday candles returned by Yahoo for " + yahooSymbol);
		}
		PriceSeries q = indicators.quote().get(0);
		if (q.open() == null || q.high() == null || q.low() == null || q.close() == null) {
			throw new IOException("Incomplete intraday candles returned by Yahoo for " + yahooSymbol);
		}

		List<Long> times = body.chart().result().get(0).timestamp();
		if (times == null) {
			throw new IOException("No candle times returned by Yahoo for " + yahooSymbol);
		}

		// Yahoo uses null for candles without a trade; drop any candle missing a value.
		int n = Math.min(Math.min(q.open().size(), q.high().size()),
				Math.min(Math.min(q.low().size(), q.close().size()), times.size()));
		List<Candle> candles = new ArrayList<>(n);
		for (int i = 0; i < n; i++) {
			Long t = times.get(i);
			Double o = q.open().get(i), h = q.high().get(i), l = q.low().get(i), c = q.close().get(i);
			if (t != null && o != null && h != null && l != null && c != null) {
				candles.add(new Candle(t, o, h, l, c));
			}
		}
		List<Candle> result = List.copyOf(candles);
		candleCache.put(cacheKey, new Cached<>(result, System.nanoTime()));
		return result;
	}

	@Override
	public List<Candle> getOptionIntradayCandles(String identifier, int timeframeMinutes) throws IOException {
		if (identifier == null || identifier.isBlank()) {
			throw new IllegalArgumentException("identifier is required");
		}
		if (!YAHOO_RANGES.containsKey(timeframeMinutes)) {
			throw new IllegalArgumentException("Unsupported timeframe " + timeframeMinutes
					+ " minutes; supported: " + new TreeSet<>(YAHOO_RANGES.keySet()));
		}
		return ticksToCandles(getOptionTicks(identifier.trim(), LIVE_CANDLE_TTL), timeframeMinutes);
	}

	@Override
	public List<Candle> getOptionIntradayCandlesBySeconds(String identifier, int seconds) throws IOException {
		if (identifier == null || identifier.isBlank()) {
			throw new IllegalArgumentException("identifier is required");
		}
		if (!TICK_CANDLE_SECONDS.contains(seconds)) {
			throw new IllegalArgumentException("Unsupported candle size " + seconds + " seconds; supported: "
					+ new TreeSet<>(TICK_CANDLE_SECONDS));
		}
		return ticksToSecondCandles(getOptionTicks(identifier.trim(), LIVE_CANDLE_TTL), seconds);
	}

	/** NSE's session opens at 09:15 IST; candle buckets are counted from then, as Yahoo's are. */
	private static final long SESSION_OPEN_MILLIS = (9 * 60 + 15) * 60_000L;

	/** IST is 5h30m ahead of UTC. */
	private static final long IST_OFFSET_MILLIS = (5 * 60 + 30) * 60_000L;

	/**
	 * Groups [epoch millis, price] ticks, oldest first, into candles of {@code timeframeMinutes}. NSE timestamps are
	 * IST wall-clock time written as if UTC. Buckets start at the 09:15 open (so 30-minute candles run 09:15, 09:45,
	 * ... like Yahoo's), and each candle's {@code time} is its true UTC start, matching Yahoo's candle times.
	 */
	static List<Candle> ticksToCandles(List<List<Double>> ticks, int timeframeMinutes) {
		return bucketTicks(ticks, timeframeMinutes * 60_000L);
	}

	/** As {@link #ticksToCandles} with candles of {@code seconds} seconds, counted from the 09:15:00 open. */
	static List<Candle> ticksToSecondCandles(List<List<Double>> ticks, int seconds) {
		return bucketTicks(ticks, seconds * 1_000L);
	}

	private static List<Candle> bucketTicks(List<List<Double>> ticks, long bucketMillis) {
		List<Candle> candles = new ArrayList<>();
		long currentBucket = Long.MIN_VALUE;
		double open = 0, high = 0, low = 0, close = 0;
		for (List<Double> tick : ticks) {
			if (tick == null || tick.size() < 2 || tick.get(0) == null || tick.get(1) == null) {
				continue;
			}
			long bucket = Math.floorDiv(tick.get(0).longValue() - SESSION_OPEN_MILLIS, bucketMillis);
			double price = tick.get(1);
			if (bucket != currentBucket) {
				if (currentBucket != Long.MIN_VALUE) {
					candles.add(new Candle(bucketStartSeconds(currentBucket, bucketMillis), open, high, low, close));
				}
				currentBucket = bucket;
				open = high = low = close = price;
			}
			else {
				high = Math.max(high, price);
				low = Math.min(low, price);
				close = price;
			}
		}
		if (currentBucket != Long.MIN_VALUE) {
			candles.add(new Candle(bucketStartSeconds(currentBucket, bucketMillis), open, high, low, close));
		}
		return List.copyOf(candles);
	}

	private static long bucketStartSeconds(long bucket, long bucketMillis) {
		return (bucket * bucketMillis + SESSION_OPEN_MILLIS - IST_OFFSET_MILLIS) / 1000;
	}

	@Override
	public OptionChain getNiftyOptionChain(String expiry) throws IOException {
		return getNseIndexOptionChain("NIFTY", expiry);
	}

	@Override
	public OptionChain getIndexOptionChain(String nseSymbol, String expiry) throws IOException {
		return getNseIndexOptionChain(nseSymbol, expiry);
	}

	@Override
	public List<String> getIndexExpiryDates(String nseSymbol) throws IOException {
		try {
			warmUpNse();
			NseContractInfo info = nseGet(NseContractInfo.class, APIConstants.NSE_CONTRACT_INFO, nseSymbol);
			if (info == null || info.expiryDates() == null) {
				throw new IOException("NSE returned no expiry dates for " + nseSymbol);
			}
			return info.expiryDates().stream().map(String::trim).toList();
		}
		catch (RestClientException e) {
			// NSE session cookies expire; refresh them once and retry.
			nseWarmedUp = false;
			try {
				warmUpNse();
				NseContractInfo info = nseGet(NseContractInfo.class, APIConstants.NSE_CONTRACT_INFO, nseSymbol);
				if (info == null || info.expiryDates() == null) {
					throw new IOException("NSE returned no expiry dates for " + nseSymbol);
				}
				return info.expiryDates().stream().map(String::trim).toList();
			}
			catch (RestClientException retryFailure) {
				throw new IOException("NSE request failed: " + retryFailure.getMessage(), retryFailure);
			}
		}
	}

	@Override
	public OptionChain bestNiftyStrike(String expiry, int timeframeMinutes, Set<TrendPattern> patterns,
			boolean requireTriangle) throws IOException {
		OptionChain chain = getNiftyOptionChain(expiry);
		OptionChain trendFiltered = filterByNiftyTrend(chain, timeframeMinutes, patterns);
		return requireTriangle ? filterBulls(trendFiltered, timeframeMinutes) : trendFiltered;
	}

	/**
	 * Drops the side of the chain that Nifty's live chart rules out: the calls after a bearish pattern
	 * (inverted cup and handle, rounded top, rectangle), the puts after a bullish one (cup and handle). Nothing is
	 * dropped when no pattern is found, or when a bearish and the bullish pattern are found at once.
	 * Only the patterns in {@code patterns} are checked; the others are ignored.
	 */
	private OptionChain filterByNiftyTrend(OptionChain chain, int timeframeMinutes, Set<TrendPattern> patterns)
			throws IOException {
		InvertedCupAndHandleResult invertedCup = patterns.contains(TrendPattern.INVERTED_CUP)
				? BearishPatternFilter.invertedCupAndHandleCheck("nifty", this, timeframeMinutes) : null;
		RoundedTopResult roundedTop = patterns.contains(TrendPattern.ROUNDED_TOP)
				? BearishPatternFilter.roundedTopCheck("nifty", this, timeframeMinutes) : null;
		BearishRectangleResult rectangle = patterns.contains(TrendPattern.RECTANGLE)
				? BearishPatternFilter.bearishRectangleCheck("nifty", this, timeframeMinutes) : null;
		CupAndHandleResult bullish = patterns.contains(TrendPattern.CUP_AND_HANDLE)
				? BullishPatternFilter.cupAndHandleCheck("nifty", this, timeframeMinutes) : null;
		TriangleBottomResult triangleBottom = patterns.contains(TrendPattern.TRIANGLE_BOTTOM)
				? BullishPatternFilter.triangleBottomCheck("nifty", this, timeframeMinutes) : null;

		boolean bearish = (invertedCup != null && invertedCup.detected())
				|| (roundedTop != null && roundedTop.detected())
				|| (rectangle != null && rectangle.detected());
		boolean bullishDetected = (bullish != null && bullish.detected())
				|| (triangleBottom != null && triangleBottom.breakoutConfirmed());
		if (bearish && bullishDetected) {
			return chain;
		}
		// The filterOut* helpers return the chain unchanged for a null result.
		OptionChain filtered = BearishPatternFilter.filterOutBearishRectangle(
				BearishPatternFilter.filterOutRoundedTop(
						BearishPatternFilter.filterOutInvertedCupAndHandle(chain, invertedCup), roundedTop),
				rectangle);
		return BullishPatternFilter.filterOutTriangleBottom(
				BullishPatternFilter.filterOutCupAndHandle(filtered, bullish, bearish), triangleBottom, bearish);
	}

	@Override
	public BuyableNowResult buyableNow(String expiry, int timeframeMinutes, Set<TrendPattern> patterns,
			int cutoffMinutes, int breakoutWithinCandles) throws IOException {
		LocalDateTime now = LocalDateTime.now(IST);
		String asOf = now.format(AS_OF);
		Optional<String> closed = BuyableNowFilter.closedReason(now, cutoffMinutes);
		if (closed.isPresent()) {
			return BuyableNowResult.closed(closed.get(), asOf, timeframeMinutes, cutoffMinutes, breakoutWithinCandles);
		}
		BuyableNowResult.Rules rules = BuyableNowResult.Rules.current(cutoffMinutes, breakoutWithinCandles);

		OptionChain chain = getNiftyOptionChain(expiry);
		if (chain.strikes() == null || chain.strikes().isEmpty()) {
			return new BuyableNowResult(true, "NSE returned an empty option chain", asOf, timeframeMinutes,
					chain.expiry(), chain.underlyingValue(), 0, List.of(), Map.of(), rules);
		}
		// 6. Index trend agrees: the same filter the Nifty Strikes page uses, unchanged.
		OptionChain allowed = filterByNiftyTrend(chain, timeframeMinutes, patterns);
		Map<Integer, OptionStrike> allowedByStrike = new HashMap<>();
		allowed.strikes().forEach(s -> allowedByStrike.put(s.strike(), s));

		int atm = BullishPatternFilter.atmIndex(chain);
		int from = Math.max(0, atm - BULL_CHECK_STRIKES_EACH_SIDE);
		int to = Math.min(chain.strikes().size() - 1, atm + BULL_CHECK_STRIKES_EACH_SIDE);

		Map<String, Integer> rejections = new HashMap<>();
		List<BuyablePick> candidates = new ArrayList<>();
		int checked = 0;
		for (OptionStrike strike : chain.strikes().subList(from, to + 1)) {
			OptionStrike kept = allowedByStrike.get(strike.strike());
			for (OptionSide side : OptionSide.values()) {
				if (side.of(strike) == null) {
					continue;
				}
				checked++;
				OptionLeg leg = kept == null ? null : side.of(kept);
				if (leg == null) {
					rejections.merge(side == OptionSide.CALL ? "Calls ruled out by a bearish Nifty pattern"
							: "Puts ruled out by a bullish Nifty pattern", 1, Integer::sum);
					continue;
				}
				// 5. Cheapest checks first, so an illiquid contract never costs an NSE chart request.
				Optional<String> quoteProblem = BuyableNowFilter.quoteRejection(leg);
				if (quoteProblem.isPresent()) {
					rejections.merge(quoteProblem.get(), 1, Integer::sum);
					continue;
				}
				BuyableNowFilter.Evaluation evaluation;
				try {
					// Both read the same cached ticks: one NSE request per contract.
					AscendingContinuousPatternResult pattern = BullishPatternFilter.ascendingContinuousTrianglePattern(
							strike, side, this, timeframeMinutes, breakoutWithinCandles);
					evaluation = BuyableNowFilter.evaluate(strike.strike(), side, leg, pattern,
							getOptionLastTickTime(leg.identifier()), now, timeframeMinutes);
				}
				catch (IOException | RuntimeException e) {
					evaluation = BuyableNowFilter.Evaluation.reject("Premium chart unavailable");
				}
				if (evaluation.accepted()) {
					candidates.add(evaluation.pick());
				}
				else {
					rejections.merge(evaluation.rejection(), 1, Integer::sum);
				}
			}
		}

		List<BuyablePick> picks = BuyableNowFilter.rank(candidates, BUYABLE_MAX_PICKS);
		String message = picks.isEmpty()
				? "Nothing is buyable right now: none of the " + checked + " contracts near the money passed every check"
				: picks.size() + " of " + checked + " contracts near the money are buyable right now";
		return new BuyableNowResult(true, message, asOf, timeframeMinutes, chain.expiry(), chain.underlyingValue(),
				checked, picks, sortedByCount(rejections), rules);
	}

	/** Most common reason first. */
	private static Map<String, Integer> sortedByCount(Map<String, Integer> counts) {
		Map<String, Integer> sorted = new LinkedHashMap<>();
		counts.entrySet().stream()
				.sorted(Map.Entry.<String, Integer>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()))
				.forEach(e -> sorted.put(e.getKey(), e.getValue()));
		return sorted;
	}

	/**
	 * Keeps only the contracts near the money whose own live premium chart shows an ascending
	 * continuous pattern (see {@link BullishPatternFilter#filterAscendingContinuousTrianglePattern}).
	 */
	private OptionChain filterBulls(OptionChain chain, int timeframeMinutes) throws IOException {
		return BullishPatternFilter.filterAscendingContinuousTrianglePattern(chain, this, timeframeMinutes,
				BULL_CHECK_STRIKES_EACH_SIDE);
	}

	private OptionChain getNseIndexOptionChain(String nseSymbol, String expiry) throws IOException {
		String cacheKey = nseSymbol + "|" + (expiry == null ? "" : expiry.trim());
		Cached<OptionChain> cached = chainCache.get(cacheKey);
		if (cached != null && cached.isFresh(CHAIN_TTL)) {
			return cached.value();
		}

		OptionChain chain;
		try {
			chain = fetchNseOptionChain(nseSymbol, expiry);
		}
		catch (IOException | RestClientException e) {
			// NSE session cookies expire; refresh them once and retry.
			nseWarmedUp = false;
			try {
				chain = fetchNseOptionChain(nseSymbol, expiry);
			}
			catch (RestClientException retryFailure) {
				throw new IOException("NSE request failed: " + retryFailure.getMessage(), retryFailure);
			}
		}
		chainCache.put(cacheKey, new Cached<>(chain, System.nanoTime()));
		return chain;
	}

	private OptionChain fetchNseOptionChain(String nseSymbol, String expiry) throws IOException {
		warmUpNse();

		String resolvedExpiry = expiry;
		if (resolvedExpiry == null || resolvedExpiry.isBlank()) {
			NseContractInfo info = nseGet(NseContractInfo.class,
					APIConstants.NSE_CONTRACT_INFO, nseSymbol);
			if (info == null || info.expiryDates() == null || info.expiryDates().isEmpty()) {
				throw new IOException("NSE returned no expiry dates for " + nseSymbol);
			}
			resolvedExpiry = info.expiryDates().get(0);
		}

		NseChainResponse body = nseGet(NseChainResponse.class,
				APIConstants.NSE_OPTION_CHAIN,
				nseSymbol, resolvedExpiry.trim());
		if (body == null || body.records() == null || body.records().data() == null) {
			throw new IOException("NSE returned no option chain for " + nseSymbol + " expiry " + resolvedExpiry);
		}

		NseRecords r = body.records();
		List<OptionStrike> strikes = r.data().stream()
				.filter(row -> row.strikePrice() != null)
				.map(row -> new OptionStrike(row.strikePrice(), toLeg(row.ce()), toLeg(row.pe())))
				.sorted(Comparator.comparingInt(OptionStrike::strike))
				.toList();

		return new OptionChain(nseSymbol, resolvedExpiry.trim(), orZero(r.underlyingValue()), r.timestamp(),
				r.expiryDates() == null ? List.of() : r.expiryDates(), strikes);
	}

	@Override
	public List<Double> getOptionIntradayCloses(String identifier, int timeframeMinutes) throws IOException {
		if (identifier == null || identifier.isBlank()) {
			throw new IllegalArgumentException("identifier is required");
		}
		if (!YAHOO_RANGES.containsKey(timeframeMinutes)) {
			throw new IllegalArgumentException("Unsupported timeframe " + timeframeMinutes
					+ " minutes; supported: " + new TreeSet<>(YAHOO_RANGES.keySet()));
		}
		String id = identifier.trim();

		List<List<Double>> ticks = getOptionTicks(id);
		// NSE timestamps are IST wall-clock time written as if UTC, so candle boundaries line up
		// with the 09:15 open when taken straight from the epoch value.
		long bucketMillis = timeframeMinutes * 60_000L;
		List<Double> closes = new ArrayList<>();
		long currentBucket = Long.MIN_VALUE;
		for (List<Double> tick : ticks) {
			if (tick == null || tick.size() < 2 || tick.get(0) == null || tick.get(1) == null) {
				continue;
			}
			long bucket = Math.floorDiv(tick.get(0).longValue(), bucketMillis);
			if (bucket != currentBucket) {
				closes.add(tick.get(1));
				currentBucket = bucket;
			}
			else {
				closes.set(closes.size() - 1, tick.get(1));
			}
		}
		return List.copyOf(closes);
	}

	@Override
	public Optional<LocalDateTime> getOptionLastTickTime(String identifier) throws IOException {
		if (identifier == null || identifier.isBlank()) {
			throw new IllegalArgumentException("identifier is required");
		}
		List<List<Double>> ticks = getOptionTicks(identifier.trim());
		for (int i = ticks.size() - 1; i >= 0; i--) {
			List<Double> tick = ticks.get(i);
			if (tick != null && !tick.isEmpty() && tick.get(0) != null) {
				// IST wall-clock time written as if UTC (see getOptionIntradayCloses), so read it back as UTC.
				return Optional.of(LocalDateTime.ofInstant(Instant.ofEpochMilli(tick.get(0).longValue()),
						ZoneOffset.UTC));
			}
		}
		return Optional.empty();
	}

	/** Raw intraday ticks for one contract from NSE, cached briefly and shared by all timeframes. */
	private List<List<Double>> getOptionTicks(String identifier) throws IOException {
		return getOptionTicks(identifier, INTRADAY_TTL);
	}

	/** As {@link #getOptionTicks(String)}, with the cache kept for {@code ttl}. */
	private List<List<Double>> getOptionTicks(String identifier, java.time.Duration ttl) throws IOException {
		Cached<List<List<Double>>> cached = optionTickCache.get(identifier);
		if (cached != null && cached.isFresh(ttl)) {
			return cached.value();
		}

		NseContractChart chart;
		try {
			warmUpNse();
			chart = nseGet(NseContractChart.class, APIConstants.NSE_CHART_DATA, identifier);
		}
		catch (RestClientException e) {
			// NSE session cookies expire; refresh them once and retry.
			nseWarmedUp = false;
			try {
				warmUpNse();
				chart = nseGet(NseContractChart.class, APIConstants.NSE_CHART_DATA, identifier);
			}
			catch (RestClientException retryFailure) {
				throw new IOException("NSE request failed: " + retryFailure.getMessage(), retryFailure);
			}
		}
		if (chart == null || chart.grapthData() == null || chart.grapthData().isEmpty()) {
			throw new IOException("NSE returned no intraday prices for " + identifier);
		}
		optionTickCache.put(identifier, new Cached<>(chart.grapthData(), System.nanoTime()));
		return chart.grapthData();
	}

	private <T> T nseGet(Class<T> type, String uri, Object... vars) {
		return nse.get()
				.uri(uri, vars)
				.header("Accept", "application/json")
				.header("Referer", APIConstants.NSE_REFERER)
				.retrieve()
				.body(type);
	}

	private void warmUpNse() {
		if (nseWarmedUp) {
			return;
		}
		// Visiting the page makes NSE set the session cookies its API checks for.
		nse.get().uri(APIConstants.NSE_OPTION_CHAIN_PAGE).header("Accept", "text/html").retrieve().toBodilessEntity();
		nseWarmedUp = true;
	}

	private static OptionLeg toLeg(NseLeg leg) {
		if (leg == null) {
			return null;
		}
		return new OptionLeg(orZero(leg.lastPrice()), orZero(leg.change()), round2(orZero(leg.pChange())),
				orZero(leg.openInterest()), orZero(leg.changeinOpenInterest()), orZero(leg.impliedVolatility()),
				orZero(leg.totalTradedVolume()), orZero(leg.buyPrice1()), orZero(leg.sellPrice1()), leg.identifier());
	}

	private static double orZero(Double v) {
		return v == null ? 0.0 : v;
	}

	private static long orZero(Long v) {
		return v == null ? 0L : v;
	}

	private static double round2(double v) {
		return Math.round(v * 100.0) / 100.0;
	}
}
