package com.example.screeners.constants;

/** Every API path and external endpoint the application serves or calls. */
public final class APIConstants {

	private APIConstants() {
	}

	// ---- Endpoints served by this application ----

	public static final String OPTIONS_BASE = "/api/options";
	public static final String OPTIONS_BY_INDEX = "/{index}";
	public static final String OPTIONS_INDEX_CHART = "/{index}/chart";
	public static final String OPTIONS_INDEX_CONTRACTS = "/{index}/contracts";
	public static final String OPTIONS_INDEX_EXPIRIES = "/{index}/expiries";
	public static final String OPTIONS_INDEX_OI = "/{index}/oi";
	public static final String OPTIONS_NIFTY_BEST = "/nifty/best";
	public static final String OPTIONS_NIFTY_ASCENDING_CONTINUOUS = "/nifty/strikes/{strike}/ascending-continuous";
	public static final String OPTIONS_NIFTY_CHAIN = "/nifty/chain";
	public static final String OPTIONS_NIFTY_BUYABLE_NOW = "/nifty/buyable-now";

	// ---- Yahoo Finance ----

	public static final String YAHOO_BASE_URL = "https://query1.finance.yahoo.com";
	public static final String YAHOO_CHART_DAILY = "/v8/finance/chart/{symbol}?interval=1d&range=1d";
	public static final String YAHOO_CHART_INTRADAY = "/v8/finance/chart/{symbol}?interval={interval}m&range={range}";

	// ---- NSE India ----

	public static final String NSE_BASE_URL = "https://www.nseindia.com";
	public static final String NSE_OPTION_CHAIN_PAGE = "/option-chain";
	public static final String NSE_REFERER = NSE_BASE_URL + NSE_OPTION_CHAIN_PAGE;
	public static final String NSE_CONTRACT_INFO = "/api/option-chain-contract-info?symbol={symbol}";
	public static final String NSE_OPTION_CHAIN = "/api/option-chain-v3?type=Indices&symbol={symbol}&expiry={expiry}";
	public static final String NSE_CHART_DATA = "/api/chart-databyindex?index={id}";

	// ---- BSE India ----

	public static final String BSE_BASE_URL = "https://api.bseindia.com";
	public static final String BSE_REFERER = "https://www.bseindia.com/";
	/** Expiry dates (and strikes) of an index's options; {@code scripCd} 1 is Sensex. */
	public static final String BSE_EXPIRY = "/BseIndiaAPI/api/ddlExpiry_IV/w?ProductType=IO&scrip_cd={scripCd}&strprice=0";
	/** Every strike of one expiry; {@code expiry} must be written {@code 31 Dec 2026}. */
	public static final String BSE_OPTION_CHAIN = "/BseIndiaAPI/api/DerivOptionChain_IV/w?Expiry={expiry}&scrip_cd={scripCd}&strprice=0";
	/** Intraday prices of one option series; {@code seriesId} is the chain's numeric {@code Series_Id}, not its code. */
	public static final String BSE_OPTION_GRAPH = "/BseIndiaAPI/api/StockReachGraph/w?scripcode={seriesId}&flag=0&fromdate=&todate=&seriesid={seriesId}";
}
