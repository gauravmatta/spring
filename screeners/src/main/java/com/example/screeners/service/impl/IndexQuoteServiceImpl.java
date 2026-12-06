package com.example.screeners.service.impl;

import java.io.IOException;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;

import com.example.screeners.dtos.InvertedCupAndHandleResult;
import com.example.screeners.dtos.OptionChain;
import com.example.screeners.dtos.OptionLeg;
import com.example.screeners.dtos.OptionStrike;
import com.example.screeners.service.IndexQuoteService;
import com.example.screeners.util.BearishPatternFilter;
import com.example.screeners.util.BullishPatternFilter;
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

	private static final Duration QUOTE_TTL = Duration.ofSeconds(5);
	private static final Duration CHAIN_TTL = Duration.ofSeconds(30);
	/** Short enough that each new bar is picked up; the frontend refreshes at most once a minute. */
	private static final Duration INTRADAY_TTL = Duration.ofSeconds(30);
	/**
	 * Candle sizes (minutes) Yahoo serves, with the history range fetched for each. 1-minute data is
	 * only available for a few days, so one session is used; longer candles need about a month to
	 * have enough bars for a cup and handle.
	 */
	/** filterBulls checks this many strikes on each side of the money (each check is an NSE request). */
	private static final int BULL_CHECK_STRIKES_EACH_SIDE = 10;
	private static final Map<Integer, String> YAHOO_RANGES = Map.of(1, "1d", 5, "1mo", 15, "1mo", 30, "1mo");
	private static final String BROWSER_UA = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 "
			+ "(KHTML, like Gecko) Chrome/124.0 Safari/537.36";
	private static final String NSE_BASE = "https://www.nseindia.com";
	private static final String NSE_REFERER = NSE_BASE + "/option-chain";

	// ---- Yahoo chart response ----

	@JsonIgnoreProperties(ignoreUnknown = true)
	record ChartResponse(Chart chart) {
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	record Chart(List<Result> result, Object error) {
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	record Result(Meta meta, Indicators indicators) {
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	record Indicators(List<PriceSeries> quote) {
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	record PriceSeries(List<Double> close) {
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
			.baseUrl("https://query1.finance.yahoo.com")
			.defaultHeader("User-Agent", "Mozilla/5.0")
			.build();

	private final RestClient nse = RestClient.builder()
			.requestFactory(new JdkClientHttpRequestFactory(HttpClient.newBuilder()
					.cookieHandler(new CookieManager(null, CookiePolicy.ACCEPT_ALL))
					.followRedirects(HttpClient.Redirect.NORMAL)
					.connectTimeout(Duration.ofSeconds(10))
					.build()))
			.baseUrl(NSE_BASE)
			.defaultHeader("User-Agent", BROWSER_UA)
			.defaultHeader("Accept-Language", "en-US,en;q=0.9")
			.build();

	private final Map<String, Cached<Quote>> quoteCache = new ConcurrentHashMap<>();
	private final Map<String, Cached<OptionChain>> chainCache = new ConcurrentHashMap<>();
	private final Map<String, Cached<List<Double>>> intradayCache = new ConcurrentHashMap<>();
	private final Map<String, Cached<List<List<Double>>>> optionTickCache = new ConcurrentHashMap<>();
	private volatile boolean nseWarmedUp;



	@Override
	public Quote getQuote(String yahooSymbol) throws IOException {
		Cached<Quote> cached = quoteCache.get(yahooSymbol);
		if (cached != null && cached.isFresh(QUOTE_TTL)) {
			return cached.value();
		}

		ChartResponse body = yahoo.get()
				.uri("/v8/finance/chart/{symbol}?interval=1d&range=1d", yahooSymbol)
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

		Quote quote = new Quote(yahooSymbol, price, round2(change), round2(changePct),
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
				.uri("/v8/finance/chart/{symbol}?interval={interval}m&range={range}", yahooSymbol,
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
	public OptionChain getNiftyOptionChain(String expiry) throws IOException {
		return getNseIndexOptionChain("NIFTY", expiry);
	}

	@Override
	public OptionChain bestNiftyStrike(String expiry, int timeframeMinutes) throws IOException {
		OptionChain chain = getNiftyOptionChain(expiry);
		OptionChain bearFiltered = filterBears(chain, timeframeMinutes);
		return filterBulls(bearFiltered, timeframeMinutes);
	}

	/**
	 * Keeps only the contracts near the money whose own live premium chart shows an ascending
	 * continuous pattern (see {@link BullishPatternFilter#filterAscendingContinuousTrianglePattern}).
	 */
	private OptionChain filterBulls(OptionChain chain, int timeframeMinutes) throws IOException {
		return BullishPatternFilter.filterAscendingContinuousTrianglePattern(chain, this, timeframeMinutes,
				BULL_CHECK_STRIKES_EACH_SIDE);
	}

	/**
	 * Removes the listings a bearish inverted cup and handle on Nifty's live chart rules out: runs
	 * the pattern check, then drops the calls from the chain when the pattern is detected.
	 */
	private OptionChain filterBears(OptionChain chain, int timeframeMinutes) throws IOException {
		InvertedCupAndHandleResult pattern = BearishPatternFilter.invertedCupAndHandleCheck("nifty", this,
				timeframeMinutes);
		return BearishPatternFilter.filterOutInvertedCupAndHandle(chain, pattern);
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
					"/api/option-chain-contract-info?symbol={symbol}", nseSymbol);
			if (info == null || info.expiryDates() == null || info.expiryDates().isEmpty()) {
				throw new IOException("NSE returned no expiry dates for " + nseSymbol);
			}
			resolvedExpiry = info.expiryDates().get(0);
		}

		NseChainResponse body = nseGet(NseChainResponse.class,
				"/api/option-chain-v3?type=Indices&symbol={symbol}&expiry={expiry}",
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

	/** Raw intraday ticks for one contract from NSE, cached briefly and shared by all timeframes. */
	private List<List<Double>> getOptionTicks(String identifier) throws IOException {
		Cached<List<List<Double>>> cached = optionTickCache.get(identifier);
		if (cached != null && cached.isFresh(INTRADAY_TTL)) {
			return cached.value();
		}

		NseContractChart chart;
		try {
			warmUpNse();
			chart = nseGet(NseContractChart.class, "/api/chart-databyindex?index={id}", identifier);
		}
		catch (RestClientException e) {
			// NSE session cookies expire; refresh them once and retry.
			nseWarmedUp = false;
			try {
				warmUpNse();
				chart = nseGet(NseContractChart.class, "/api/chart-databyindex?index={id}", identifier);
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
				.header("Referer", NSE_REFERER)
				.retrieve()
				.body(type);
	}

	private void warmUpNse() {
		if (nseWarmedUp) {
			return;
		}
		// Visiting the page makes NSE set the session cookies its API checks for.
		nse.get().uri("/option-chain").header("Accept", "text/html").retrieve().toBodilessEntity();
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
