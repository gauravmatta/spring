package com.algotrade.screener.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import com.algotrade.screener.model.OptionType;
import com.algotrade.screener.model.Underlying;

import java.time.Instant;
import java.time.LocalDate;

/** A buy recommendation, stored the first time it is generated (audit / history). */
@Entity
@Table(name = "recommendation")
@Getter
@Setter
@NoArgsConstructor
public class Recommendation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "signal_key", nullable = false, unique = true)
    private String signalKey;

    @Enumerated(EnumType.STRING)
    private Underlying underlying;

    private String symbol;

    @Enumerated(EnumType.STRING)
    @Column(name = "option_type")
    private OptionType optionType;

    private int strike;
    private LocalDate expiry;

    @Column(name = "lot_size")
    private int lotSize;

    @Column(name = "timeframe_minutes")
    private int timeframeMinutes;

    @Column(name = "generated_at")
    private Instant generatedAt;

    @Column(name = "valid_until")
    private Instant validUntil;

    private double spot;

    @Column(name = "breakout_level")
    private double breakoutLevel;

    @Column(name = "index_stop")
    private double indexStop;

    @Column(name = "index_target")
    private double indexTarget;

    private double ltp;
    private double bid;
    private double ask;

    @Column(name = "spread_pct")
    private double spreadPct;

    /** Recommended buy price (limit at the current ask). */
    @Column(name = "entry_price")
    private double entryPrice;

    /** Do not pay more than this - above it the setup is chasing. */
    @Column(name = "max_buy_price")
    private double maxBuyPrice;

    @Column(name = "stop_loss")
    private double stopLoss;

    private double target;

    @Column(name = "reward_risk")
    private double rewardRisk;

    @Column(name = "risk_per_lot")
    private double riskPerLot;

    @Column(name = "reward_per_lot")
    private double rewardPerLot;

    @Column(name = "capital_per_lot")
    private double capitalPerLot;

    private double delta;
    private double iv;
    private long volume;

    @Column(name = "open_interest")
    private long openInterest;

    @Column(name = "last_tick_time")
    private Instant lastTickTime;

    @Column(name = "tick_age_seconds")
    private long tickAgeSeconds;

    /** true when the premium was modeled (Black-Scholes) instead of quoted. */
    private boolean modeled;

    private double score;

    /** Newline separated list of checks that passed. */
    @Column(length = 2000)
    private String checks;
}
