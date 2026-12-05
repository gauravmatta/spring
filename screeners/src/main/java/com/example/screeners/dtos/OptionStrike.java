package com.example.screeners.dtos;

/** A strike with its call (CE) and put (PE); either side may be null if not listed. */
public record OptionStrike(int strike, OptionLeg call, OptionLeg put) {
}
