package com.example.screeners.service.impl;

import static com.example.screeners.constants.AppConstants.CHAIN_TTL;

import java.io.IOException;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.http.HttpClient;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Locale;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import javax.net.ssl.SSLParameters;

import com.example.screeners.constants.APIConstants;
import com.example.screeners.constants.AppConstants;
import com.example.screeners.dtos.Candle;
import com.example.screeners.dtos.OptionChain;
import com.example.screeners.dtos.OptionLeg;
import com.example.screeners.dtos.OptionStrike;
import com.example.screeners.service.BseOptionService;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * BSE India's website API, which Sensex options are listed on. Like NSE's it is unofficial. Its CDN
 * (Akamai) answers 403 to clients that don't look like a browser: plain {@code curl} and HTTP/1.1 are
 * refused, while HTTP/2 with browser-style headers is let through, so the client is built that way.
 */
@Service
public class BseOptionServiceImpl implements BseOptionService {

	/** Expiry lists change about once a week, so they are fetched rarely. */
	private static final Duration EXPIRY_TTL = Duration.ofMinutes(10);

	private static final String BROWSER_UA = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) "
			+ "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/150.0.0.0 Safari/537.36";

	// ---- BSE responses ----

	@JsonIgnoreProperties(ignoreUnknown = true)
	record BseExpiryResponse(@JsonProperty("Table1") List<BseExpiry> expiries) {
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	record BseExpiry(@JsonProperty("ExpiryDate") String expiryDate) {
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	record BseChainResponse(@JsonProperty("Table") List<BseRow> rows, @JsonProperty("ASON") BseAsOn asOn) {
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	record BseAsOn(@JsonProperty("DT_TM") String timestamp) {
	}

	/** One strike. BSE sends every number as text, call fields prefixed {@code C_} and put fields unprefixed. */
	@JsonIgnoreProperties(ignoreUnknown = true)
	record BseRow(
			@JsonProperty("Strike_Price1") String strike,
			@JsonProperty("UlaValue") String underlying,
			@JsonProperty("C_Series_Code") String callCode,
			@JsonProperty("C_Series_Id") String callSeriesId,
			@JsonProperty("Series_Id") String putSeriesId,
			@JsonProperty("C_Open_Interest") String callOi,
			@JsonProperty("C_Absolute_Change_OI") String callChangeOi,
			@JsonProperty("C_Last_Trd_Price") String callLtp,
			@JsonProperty("C_NetChange") String callChange,
			@JsonProperty("C_Vol_Traded") String callVolume,
			@JsonProperty("C_IV") String callIv,
			@JsonProperty("p_Series_Code") String putCode,
			@JsonProperty("Open_Interest") String putOi,
			@JsonProperty("Absolute_Change_OI") String putChangeOi,
			@JsonProperty("Last_Trd_Price") String putLtp,
			@JsonProperty("NetChange") String putChange,
			@JsonProperty("Vol_Traded") String putVolume,
			@JsonProperty("IV") String putIv) {
	}

	/** The graph's {@code Data} is itself a JSON string: newest tick first, price in {@code vale1}. */
	@JsonIgnoreProperties(ignoreUnknown = true)
	record BseGraphResponse(@JsonProperty("Data") String data) {
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	record BseTick(@JsonProperty("dttm") String time, @JsonProperty("vale1") String price) {
	}

	private record CachedDates(List<String> value, long fetchedAtNanos) {
		boolean isFresh() {
			return System.nanoTime() - fetchedAtNanos < EXPIRY_TTL.toNanos();
		}
	}

	private record CachedChain(OptionChain value, long fetchedAtNanos) {
		boolean isFresh() {
			return System.nanoTime() - fetchedAtNanos < CHAIN_TTL.toNanos();
		}
	}

	@FunctionalInterface
	private interface Fetch<T> {
		T get() throws IOException;
	}

	private final RestClient bse = RestClient.builder()
			.requestFactory(new JdkClientHttpRequestFactory(HttpClient.newBuilder()
					.version(HttpClient.Version.HTTP_2)
					.sslParameters(tls13Only())
					.cookieHandler(new CookieManager(null, CookiePolicy.ACCEPT_ALL))
					.followRedirects(HttpClient.Redirect.NORMAL)
					.connectTimeout(Duration.ofSeconds(10))
					.build()))
			.baseUrl(APIConstants.BSE_BASE_URL)
			.defaultHeader("User-Agent", BROWSER_UA)
			.defaultHeader("Accept", "application/json, text/plain, */*")
			.defaultHeader("Accept-Language", "en-US,en;q=0.9")
			.defaultHeader("Referer", APIConstants.BSE_REFERER)
			.defaultHeader("sec-ch-ua", "\"Not;A=Brand\";v=\"8\", \"Chromium\";v=\"150\"")
			.defaultHeader("sec-ch-ua-mobile", "?0")
			.defaultHeader("sec-ch-ua-platform", "\"macOS\"")
			.defaultHeader("sec-fetch-dest", "empty")
			.defaultHeader("sec-fetch-mode", "cors")
			.defaultHeader("sec-fetch-site", "same-site")
			.build();

	/**
	 * BSE's CDN answers 403 to a TLS 1.2 handshake whatever the headers, and accepts TLS 1.3. The JDK client offers
	 * 1.2 by default, so it is restricted to 1.3 here.
	 */
	private static SSLParameters tls13Only() {
		SSLParameters params = new SSLParameters();
		params.setProtocols(new String[] { "TLSv1.3" });
		return params;
	}

	private static final JsonMapper JSON = JsonMapper.builder().build();
	private static final DateTimeFormatter TICK_TIME = DateTimeFormatter.ofPattern("EEE MMM dd uuuu HH:mm:ss", Locale.ENGLISH);

	/** BSE's numeric series id for each contract code, learned from the chains fetched so far. */
	private final Map<String, String> seriesIds = new ConcurrentHashMap<>();

	private record CachedTicks(List<List<Double>> value, long fetchedAtNanos) {
		boolean isFresh() {
			return System.nanoTime() - fetchedAtNanos < AppConstants.LIVE_CANDLE_TTL.toNanos();
		}
	}

	private final Map<String, CachedTicks> tickCache = new ConcurrentHashMap<>();
	private final Map<Integer, CachedDates> expiryCache = new ConcurrentHashMap<>();
	private final Map<String, CachedChain> chainCache = new ConcurrentHashMap<>();

	@Override
	public List<String> getExpiryDates(int scripCode) throws IOException {
		CachedDates cached = expiryCache.get(scripCode);
		if (cached != null && cached.isFresh()) {
			return cached.value();
		}
		List<String> dates = withRetry(() -> fetchExpiryDates(scripCode));
		expiryCache.put(scripCode, new CachedDates(dates, System.nanoTime()));
		return dates;
	}

	@Override
	public OptionChain getOptionChain(int scripCode, String expiry) throws IOException {
		List<String> expiryDates = getExpiryDates(scripCode);
		String resolved = expiry == null || expiry.isBlank() ? expiryDates.get(0) : expiry.trim();

		String cacheKey = scripCode + "|" + resolved;
		CachedChain cached = chainCache.get(cacheKey);
		if (cached != null && cached.isFresh()) {
			return cached.value();
		}
		OptionChain chain = withRetry(() -> fetchOptionChain(scripCode, resolved, expiryDates));
		chainCache.put(cacheKey, new CachedChain(chain, System.nanoTime()));
		return chain;
	}

	@Override
	public List<Candle> getOptionIntradayCandles(String contract, int timeframeMinutes) throws IOException {
		return IndexQuoteServiceImpl.ticksToCandles(getTicks(contract), timeframeMinutes);
	}

	@Override
	public List<Candle> getOptionIntradayCandlesBySeconds(String contract, int seconds) throws IOException {
		return IndexQuoteServiceImpl.ticksToSecondCandles(getTicks(contract), seconds);
	}

	/**
	 * Today's [epoch millis, price] ticks of a contract, oldest first. As NSE's feed is, the time is IST wall-clock
	 * time written as if UTC, which is what the candle bucketing expects.
	 */
	private List<List<Double>> getTicks(String contract) throws IOException {
		if (contract == null || contract.isBlank()) {
			throw new IllegalArgumentException("contract is required");
		}
		String code = contract.trim();
		String seriesId = seriesIds.get(code);
		if (seriesId == null) {
			throw new IOException("Unknown BSE contract " + code + ": its option chain has not been loaded");
		}
		CachedTicks cached = tickCache.get(code);
		if (cached != null && cached.isFresh()) {
			return cached.value();
		}
		List<List<Double>> ticks = withRetry(() -> fetchTicks(seriesId, code));
		tickCache.put(code, new CachedTicks(ticks, System.nanoTime()));
		return ticks;
	}

	private List<List<Double>> fetchTicks(String seriesId, String code) throws IOException {
		BseGraphResponse body = bse.get()
				.uri(APIConstants.BSE_OPTION_GRAPH, Map.of("seriesId", seriesId))
				.retrieve()
				.body(BseGraphResponse.class);
		if (body == null || body.data() == null || body.data().isBlank()) {
			throw new IOException("BSE returned no intraday prices for " + code);
		}
		List<BseTick> raw;
		try {
			raw = JSON.readValue(body.data(), new TypeReference<List<BseTick>>() {
			});
		}
		catch (JacksonException e) {
			throw new IOException("BSE sent unreadable intraday prices for " + code + ": " + e.getMessage(), e);
		}
		List<List<Double>> ticks = new ArrayList<>(raw.size());
		for (BseTick t : raw) {
			if (t.time() == null || t.price() == null) {
				continue;
			}
			double price = number(t.price());
			if (price <= 0) {
				continue;
			}
			try {
				long millis = LocalDateTime.parse(t.time().trim(), TICK_TIME).toEpochSecond(ZoneOffset.UTC) * 1000;
				ticks.add(List.of((double) millis, price));
			}
			catch (DateTimeParseException e) {
				// A tick with an unreadable time is skipped rather than failing the chart.
			}
		}
		if (ticks.isEmpty()) {
			throw new IOException("BSE returned no intraday prices for " + code);
		}
		// BSE lists the newest tick first.
		Collections.reverse(ticks);
		return ticks;
	}

	/** One retry covers a transient CDN refusal or a dropped connection. */
	private <T> T withRetry(Fetch<T> fetch) throws IOException {
		try {
			return fetch.get();
		}
		catch (RestClientException | IOException first) {
			try {
				return fetch.get();
			}
			catch (RestClientException retryFailure) {
				throw new IOException("BSE request failed: " + retryFailure.getMessage(), retryFailure);
			}
		}
	}

	private List<String> fetchExpiryDates(int scripCode) throws IOException {
		BseExpiryResponse body = bse.get()
				.uri(APIConstants.BSE_EXPIRY, scripCode)
				.retrieve()
				.body(BseExpiryResponse.class);
		if (body == null || body.expiries() == null || body.expiries().isEmpty()) {
			throw new IOException("BSE returned no expiry dates for scrip " + scripCode);
		}
		return body.expiries().stream()
				.map(BseExpiry::expiryDate)
				.filter(d -> d != null && !d.isBlank())
				// BSE writes "31 Dec 2026"; NSE and this app use "31-Dec-2026".
				.map(d -> d.trim().replaceAll("\\s+", "-"))
				// BSE keeps listing an expiry the day after it lapses, but its chain comes back empty.
				.filter(BseOptionServiceImpl::notExpired)
				.toList();
	}

	private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
	private static final DateTimeFormatter EXPIRY_FORMAT = DateTimeFormatter.ofPattern("dd-MMM-uuuu", Locale.ENGLISH);

	/** True on the expiry day itself; an unparseable date is kept rather than hidden. */
	private static boolean notExpired(String expiry) {
		try {
			return !LocalDate.parse(expiry, EXPIRY_FORMAT).isBefore(LocalDate.now(IST));
		}
		catch (DateTimeParseException e) {
			return true;
		}
	}

	private OptionChain fetchOptionChain(int scripCode, String expiry, List<String> expiryDates) throws IOException {
		BseChainResponse body = bse.get()
				// The chain call only matches the spaced spelling; "31-Dec-2026" comes back empty.
				.uri(APIConstants.BSE_OPTION_CHAIN, expiry.replace('-', ' '), scripCode)
				.retrieve()
				.body(BseChainResponse.class);
		if (body == null || body.rows() == null || body.rows().isEmpty()) {
			throw new IOException("BSE returned no option chain for scrip " + scripCode + " expiry " + expiry);
		}

		for (BseRow r : body.rows()) {
			if (r.callCode() != null && r.callSeriesId() != null && !r.callSeriesId().isBlank()) {
				seriesIds.put(r.callCode().trim(), r.callSeriesId().trim());
			}
			if (r.putCode() != null && r.putSeriesId() != null && !r.putSeriesId().isBlank()) {
				seriesIds.put(r.putCode().trim(), r.putSeriesId().trim());
			}
		}

		List<OptionStrike> strikes = body.rows().stream()
				.filter(r -> r.strike() != null && !r.strike().isBlank())
				.map(r -> new OptionStrike((int) Math.round(number(r.strike())),
						leg(r.callCode(), r.callLtp(), r.callChange(), r.callOi(), r.callChangeOi(), r.callIv(),
								r.callVolume()),
						leg(r.putCode(), r.putLtp(), r.putChange(), r.putOi(), r.putChangeOi(), r.putIv(),
								r.putVolume())))
				.sorted(Comparator.comparingInt(OptionStrike::strike))
				.toList();

		double underlying = number(body.rows().get(0).underlying());
		String asOf = body.asOn() == null || body.asOn().timestamp() == null ? null : body.asOn().timestamp().trim();
		return new OptionChain("SENSEX", expiry, underlying, asOf, expiryDates, strikes);
	}

	private static OptionLeg leg(String code, String ltp, String change, String oi, String changeOi, String iv,
			String volume) {
		return new OptionLeg(number(ltp), number(change), 0, (long) number(oi), (long) number(changeOi), number(iv),
				(long) number(volume), 0, 0, code);
	}

	/** BSE sends numbers as text, with thousands separators in places and an empty string for "none". */
	private static double number(String text) {
		if (text == null) {
			return 0;
		}
		String cleaned = text.replace(",", "").trim();
		if (cleaned.isEmpty()) {
			return 0;
		}
		try {
			return Double.parseDouble(cleaned);
		}
		catch (NumberFormatException e) {
			return 0;
		}
	}
}
