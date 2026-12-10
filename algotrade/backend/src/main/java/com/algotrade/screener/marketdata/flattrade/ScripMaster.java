package com.algotrade.screener.marketdata.flattrade;

import com.algotrade.screener.model.OptionType;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Index option contracts from Flattrade's public scrip master
 * ({@code Nfo_Index_Derivatives.csv}, {@code Bfo_Index_Derivatives.csv}), columns:
 * Exchange,Token,Lotsize,Symbol,Tradingsymbol,Instrument,Expiry,Strike,Optiontype.
 * The exchange is the source of truth for expiries, strike steps and lot sizes.
 */
public final class ScripMaster {

    public record Contract(String exch, String token, int lotSize, String symbol, String tradingSymbol,
                           LocalDate expiry, int strike, OptionType type) {
    }

    private static final DateTimeFormatter EXPIRY = new DateTimeFormatterBuilder()
            .parseCaseInsensitive().appendPattern("dd-MMM-yyyy").toFormatter(Locale.ENGLISH);

    private final List<Contract> contracts = new ArrayList<>();
    private final Map<String, Contract> byTradingSymbol = new HashMap<>();

    /** Adds the OPTIDX rows of one CSV file. */
    public void addCsv(String csv) {
        String[] lines = csv.split("\\r?\\n");
        if (lines.length == 0) {
            return;
        }
        List<String> header = List.of(lines[0].trim().split(","));
        int iExch = header.indexOf("Exchange");
        int iTok = header.indexOf("Token");
        int iLot = header.indexOf("Lotsize");
        int iSym = header.indexOf("Symbol");
        int iTs = header.indexOf("Tradingsymbol");
        int iInst = header.indexOf("Instrument");
        int iExp = header.indexOf("Expiry");
        int iStr = header.indexOf("Strike");
        int iOpt = header.indexOf("Optiontype");
        if (List.of(iExch, iTok, iLot, iSym, iTs, iInst, iExp, iStr, iOpt).contains(-1)) {
            throw new IllegalStateException("Unexpected scrip master header: " + lines[0]);
        }
        for (int i = 1; i < lines.length; i++) {
            String[] c = lines[i].split(",", -1);
            if (c.length < header.size() || !"OPTIDX".equals(c[iInst].trim())) {
                continue;
            }
            OptionType type = switch (c[iOpt].trim()) {
                case "CE" -> OptionType.CE;
                case "PE" -> OptionType.PE;
                default -> null;
            };
            if (type == null) {
                continue;
            }
            Contract k = new Contract(c[iExch].trim(), c[iTok].trim(), Integer.parseInt(c[iLot].trim()),
                    c[iSym].trim(), c[iTs].trim(), LocalDate.parse(c[iExp].trim(), EXPIRY),
                    (int) Math.round(Double.parseDouble(c[iStr].trim())), type);
            contracts.add(k);
            byTradingSymbol.put(k.tradingSymbol(), k);
        }
    }

    public boolean isEmpty() {
        return contracts.isEmpty();
    }

    public Contract bySymbol(String tradingSymbol) {
        return byTradingSymbol.get(tradingSymbol);
    }

    /** Earliest listed expiry that has not yet passed (an expiry is over after 15:15 IST on its day). */
    public LocalDate nearestExpiry(String symbol, ZonedDateTime nowIst) {
        LocalDate today = nowIst.toLocalDate();
        boolean afterClose = nowIst.toLocalTime().isAfter(LocalTime.of(15, 15));
        return contracts.stream()
                .filter(k -> k.symbol().equals(symbol))
                .map(Contract::expiry)
                .filter(e -> e.isAfter(today) || (e.equals(today) && !afterClose))
                .min(Comparator.naturalOrder())
                .orElseThrow(() -> new IllegalStateException("No live " + symbol + " option expiry in the scrip master"));
    }

    /** Contracts of one side for an expiry, sorted by strike. */
    public List<Contract> strikes(String symbol, LocalDate expiry, OptionType type) {
        return contracts.stream()
                .filter(k -> k.symbol().equals(symbol) && k.expiry().equals(expiry) && k.type() == type)
                .sorted(Comparator.comparingInt(Contract::strike))
                .toList();
    }
}
